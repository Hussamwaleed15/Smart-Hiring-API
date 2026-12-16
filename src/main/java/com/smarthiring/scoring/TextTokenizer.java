package com.smarthiring.scoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TextTokenizer {
    private static final Pattern TOKEN_PATTERN = Pattern.compile("[a-z0-9][a-z0-9+#.-]*");

    private static final Set<String> STOPWORDS = Set.of(
            "in", "on", "at", "to", "of", "by", "as", "an", "is", "it", "or", "be",
            "the", "and", "for", "with", "that", "this", "from", "are", "was", "were",
            "have", "has", "had", "not", "but", "you", "your", "our", "their", "will",
            "can", "all", "any", "into", "over", "under", "about", "more", "than", "also",
            "such", "its", "been", "being", "who", "whom", "which", "what", "when", "where",
            "why", "how", "per", "via", "using", "used", "use"
    );

    private TextTokenizer() {
    }

    public static List<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String lower = text.toLowerCase(Locale.ROOT);
        Matcher matcher = TOKEN_PATTERN.matcher(lower);
        List<String> tokens = new ArrayList<>();
        while (matcher.find()) {
            String token = trimTrailingPunctuation(matcher.group());
            if (token.isEmpty()) {
                continue;
            }
            if (token.length() == 1 && !token.equals("c") && !token.equals("r")) {
                continue;
            }
            if (STOPWORDS.contains(token)) {
                continue;
            }
            String canonical = SkillNormalizer.normalize(token);
            tokens.add(canonical.isEmpty() ? token : canonical);
        }
        return tokens;
    }

    private static String trimTrailingPunctuation(String raw) {
        int end = raw.length();
        while (end > 0) {
            char c = raw.charAt(end - 1);
            if (c == '.' || c == '-') {
                end--;
            } else {
                break;
            }
        }
        return raw.substring(0, end);
    }
}
