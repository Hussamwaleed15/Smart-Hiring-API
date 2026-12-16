package com.smarthiring.applications;

import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class CvTextExtractor {
    private static final Pattern PDF_STREAM_PATTERN = Pattern.compile("stream\\r?\\n([\\s\\S]*?)\\r?\\nendstream");
    private static final Pattern PDF_TEXT_OBJECT_PATTERN = Pattern.compile("BT([\\s\\S]*?)ET");
    private static final Pattern PDF_PAREN_STRING_PATTERN = Pattern.compile("\\(([^()\\\\]*(?:\\\\.[^()\\\\]*)*)\\)");

    public CvExtractionResult extract(String fileName, String contentType, byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return CvExtractionResult.unreadable("empty file");
        }
        String lowerName = fileName == null ? "" : fileName.trim().toLowerCase(Locale.ROOT);
        String text;
        try {
            if (lowerName.endsWith(".txt")) {
                text = extractTxt(bytes);
            } else if (lowerName.endsWith(".docx")) {
                text = extractDocx(bytes);
            } else if (lowerName.endsWith(".pdf")) {
                text = extractPdf(bytes);
            } else {
                return CvExtractionResult.unreadable("unsupported file extension");
            }
        } catch (Exception exception) {
            return CvExtractionResult.unreadable("failed to parse cv file");
        }

        if (text == null) {
            return CvExtractionResult.unreadable("no readable text found");
        }
        String cleaned = sanitize(text);
        if (cleaned.isBlank()) {
            return CvExtractionResult.unreadable("extracted cv text is blank");
        }
        if (cleaned.codePointCount(0, cleaned.length()) > ApplicationLimits.CV_TEXT_MAX_LENGTH) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.CV_TOO_LARGE,
                    "extracted cv text exceeds 100000 characters"
            );
        }
        return CvExtractionResult.readable(cleaned);
    }

    private String extractTxt(byte[] bytes) {
        String raw = new String(bytes, StandardCharsets.UTF_8);
        if (!raw.isEmpty() && raw.charAt(0) == '\uFEFF') {
            return raw.substring(1);
        }
        return raw;
    }

    private String extractDocx(byte[] bytes) throws Exception {
        byte[] documentXml = null;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if ("word/document.xml".equals(entry.getName())) {
                    documentXml = readBounded(zip, 10_000_000);
                    break;
                }
            }
        }
        if (documentXml == null || documentXml.length == 0) {
            return null;
        }
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setNamespaceAware(true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        Document document = builder.parse(new ByteArrayInputStream(documentXml));

        StringBuilder out = new StringBuilder();
        NodeList paragraphs = document.getElementsByTagNameNS("*", "p");
        if (paragraphs.getLength() > 0) {
            for (int i = 0; i < paragraphs.getLength(); i++) {
                String line = collectTextNodes(paragraphs.item(i));
                if (!line.isBlank()) {
                    if (out.length() > 0) {
                        out.append('\n');
                    }
                    out.append(line.trim());
                }
            }
        } else {
            out.append(collectTextNodes(document.getDocumentElement()));
        }
        return out.toString();
    }

    private String collectTextNodes(Node root) {
        StringBuilder sb = new StringBuilder();
        collectRecursive(root, sb);
        return sb.toString();
    }

    private void collectRecursive(Node node, StringBuilder sb) {
        if (node == null) {
            return;
        }
        String local = node.getLocalName();
        if ("t".equals(local)) {
            sb.append(node.getTextContent());
        } else if ("tab".equals(local) || "br".equals(local)) {
            sb.append(' ');
        }
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            collectRecursive(children.item(i), sb);
        }
    }

    private String extractPdf(byte[] bytes) {
        String header = new String(bytes, 0, Math.min(bytes.length, 8), StandardCharsets.ISO_8859_1);
        if (!header.startsWith("%PDF-")) {
            return null;
        }
        String rawLatin = new String(bytes, StandardCharsets.ISO_8859_1);
        StringBuilder extracted = new StringBuilder();

        appendPdfTextObjects(rawLatin, extracted);

        Matcher streamMatcher = PDF_STREAM_PATTERN.matcher(rawLatin);
        while (streamMatcher.find()) {
            int start = streamMatcher.start(1);
            int end = streamMatcher.end(1);
            if (end > start) {
                byte[] streamBytes = new byte[end - start];
                System.arraycopy(bytes, start, streamBytes, 0, end - start);
                byte[] inflated = tryInflate(streamBytes);
                if (inflated != null) {
                    String streamText = new String(inflated, StandardCharsets.ISO_8859_1);
                    appendPdfTextObjects(streamText, extracted);
                }
            }
        }
        return extracted.toString();
    }

    private void appendPdfTextObjects(String source, StringBuilder out) {
        Matcher btMatcher = PDF_TEXT_OBJECT_PATTERN.matcher(source);
        while (btMatcher.find()) {
            String block = btMatcher.group(1);
            Matcher strMatcher = PDF_PAREN_STRING_PATTERN.matcher(block);
            StringBuilder line = new StringBuilder();
            while (strMatcher.find()) {
                String unescaped = unescapePdfLiteral(strMatcher.group(1));
                if (!unescaped.isEmpty()) {
                    if (line.length() > 0 && !Character.isWhitespace(line.charAt(line.length() - 1))) {
                        line.append(' ');
                    }
                    line.append(unescaped);
                }
            }
            String trimmed = line.toString().trim();
            if (!trimmed.isEmpty()) {
                if (out.length() > 0) {
                    out.append('\n');
                }
                out.append(trimmed);
            }
        }
    }

    private String unescapePdfLiteral(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' && i + 1 < value.length()) {
                char next = value.charAt(++i);
                switch (next) {
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case '(', ')', '\\' -> sb.append(next);
                    default -> sb.append(next);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private byte[] tryInflate(byte[] compressed) {
        try (InflaterInputStream inflater = new InflaterInputStream(new ByteArrayInputStream(compressed))) {
            return readBounded(inflater, 10_000_000);
        } catch (IOException exception) {
            return null;
        }
    }

    private byte[] readBounded(java.io.InputStream input, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new IOException("decompressed content exceeds limit");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private String sanitize(String text) {
        return text.replace("\0", "").trim();
    }
}
