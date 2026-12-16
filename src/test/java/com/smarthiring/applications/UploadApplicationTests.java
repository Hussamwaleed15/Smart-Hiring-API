package com.smarthiring.applications;

import com.smarthiring.messaging.ApplicationMessage;
import com.smarthiring.redis.RedisKeySchema;
import com.smarthiring.system.SystemMetricsRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UploadApplicationTests {

    private static final Instant NOW = Instant.parse("2026-12-16T00:00:00Z");

    private ApplicationJobGuard jobGuard;
    private ApplicationDeduplicationStore dedupStore;
    private ApplicationEventPublisher publisher;
    private StringRedisTemplate redisTemplate;
    private HashOperations<String, Object, Object> hashOps;
    private SystemMetricsRegistry metricsRegistry;
    private MockMvc mockMvc;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        jobGuard = mock(ApplicationJobGuard.class);
        dedupStore = mock(ApplicationDeduplicationStore.class);
        publisher = mock(ApplicationEventPublisher.class);
        redisTemplate = mock(StringRedisTemplate.class);
        hashOps = mock(HashOperations.class);
        when(redisTemplate.opsForHash()).thenReturn(hashOps);
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        metricsRegistry = new SystemMetricsRegistry(fixedClock);

        SingleApplicationService singleService = new SingleApplicationService(
                new ApplicationJsonCodec(),
                jobGuard,
                dedupStore,
                publisher,
                metricsRegistry,
                fixedClock
        );
        UploadApplicationService uploadService = new UploadApplicationService(
                new CvTextExtractor(),
                singleService,
                jobGuard,
                dedupStore,
                redisTemplate,
                RedisKeySchema.DEFAULT,
                metricsRegistry,
                fixedClock
        );
        mockMvc = MockMvcBuilders.standaloneSetup(new UploadApplicationController(uploadService)).build();
    }

    @Test
    void uploadTxtFileExtractsTextAndPublishesApplication() throws Exception {
        when(jobGuard.requireOpenJob(2001L)).thenReturn(new JobEligibilitySnapshot(2001L, 1, "OPEN", null));
        when(dedupStore.reserve(eq(2001L), eq("sara@example.com"), anyString()))
                .thenReturn(EmailReservationStatus.RESERVED);

        MockMultipartFile file = new MockMultipartFile(
                "cv",
                "sara_cv.txt",
                "text/plain",
                "Senior Python engineer with 5 years Kafka experience".getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(multipart("/api/v1/jobs/2001/applications/upload")
                        .file(file)
                        .param("name", "Sara Ali")
                        .param("email", "sara@example.com")
                        .param("application_id", "upload-txt-1"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("accepted"))
                .andExpect(jsonPath("$.application_id").value("upload-txt-1"));

        ArgumentCaptor<ApplicationMessage> captor = ArgumentCaptor.forClass(ApplicationMessage.class);
        verify(publisher).publish(captor.capture());
        assertThat(captor.getValue().cvText()).contains("Senior Python engineer");
    }

    @Test
    void uploadDocxFileExtractsParagraphText() throws Exception {
        when(jobGuard.requireOpenJob(2001L)).thenReturn(new JobEligibilitySnapshot(2001L, 1, "OPEN", null));
        when(dedupStore.reserve(2001L, "omar@example.com", "upload-docx-1"))
                .thenReturn(EmailReservationStatus.RESERVED);

        byte[] docxBytes = createMinimalDocx("Omar Hassan", "Backend Engineer Java Redis Docker");
        MockMultipartFile file = new MockMultipartFile(
                "cv",
                "omar_cv.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                docxBytes
        );

        mockMvc.perform(multipart("/api/v1/jobs/2001/applications/upload")
                        .file(file)
                        .param("name", "Omar Hassan")
                        .param("email", "omar@example.com")
                        .param("application_id", "upload-docx-1"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.application_id").value("upload-docx-1"));

        ArgumentCaptor<ApplicationMessage> captor = ArgumentCaptor.forClass(ApplicationMessage.class);
        verify(publisher).publish(captor.capture());
        assertThat(captor.getValue().cvText()).contains("Backend Engineer Java Redis Docker");
    }

    @Test
    void uploadPdfWithFlateStreamExtractsText() throws Exception {
        when(jobGuard.requireOpenJob(2001L)).thenReturn(new JobEligibilitySnapshot(2001L, 1, "OPEN", null));
        when(dedupStore.reserve(2001L, "mona@example.com", "upload-pdf-1"))
                .thenReturn(EmailReservationStatus.RESERVED);

        byte[] pdfBytes = createFlatePdf("Mona Tarek MSc Python Kubernetes");
        MockMultipartFile file = new MockMultipartFile(
                "cv",
                "mona_cv.pdf",
                "application/pdf",
                pdfBytes
        );

        mockMvc.perform(multipart("/api/v1/jobs/2001/applications/upload")
                        .file(file)
                        .param("name", "Mona Tarek")
                        .param("email", "mona@example.com")
                        .param("application_id", "upload-pdf-1"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.application_id").value("upload-pdf-1"));

        ArgumentCaptor<ApplicationMessage> captor = ArgumentCaptor.forClass(ApplicationMessage.class);
        verify(publisher).publish(captor.capture());
        assertThat(captor.getValue().cvText()).contains("Mona Tarek MSc Python Kubernetes");
    }

    @Test
    void uploadUnreadablePdfIsAcceptedAndMarkedFailed() throws Exception {
        when(jobGuard.requireOpenJob(2001L)).thenReturn(new JobEligibilitySnapshot(2001L, 1, "OPEN", null));
        when(dedupStore.reserve(2001L, "corrupt@example.com", "upload-bad-1"))
                .thenReturn(EmailReservationStatus.RESERVED);

        MockMultipartFile file = new MockMultipartFile(
                "cv",
                "broken.pdf",
                "application/pdf",
                "not-a-valid-pdf-binary".getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(multipart("/api/v1/jobs/2001/applications/upload")
                        .file(file)
                        .param("name", "Test User")
                        .param("email", "corrupt@example.com")
                        .param("application_id", "upload-bad-1"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.application_id").value("upload-bad-1"));

        verify(hashOps).increment("job:2001", "failed", 1L);
        assertThat(metricsRegistry.snapshot(1).applicationsFailed()).isEqualTo(1L);
    }

    @Test
    void uploadUnsupportedTypeReturns415AndOversizedReturns413() throws Exception {
        MockMultipartFile exe = new MockMultipartFile(
                "cv",
                "virus.exe",
                "application/octet-stream",
                "binary".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/v1/jobs/2001/applications/upload")
                        .file(exe)
                        .param("name", "Sara")
                        .param("email", "sara@example.com"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_CV_TYPE"));

        byte[] oversized = new byte[(int) ApplicationLimits.CV_FILE_MAX_BYTES + 1];
        MockMultipartFile huge = new MockMultipartFile("cv", "huge.txt", "text/plain", oversized);
        mockMvc.perform(multipart("/api/v1/jobs/2001/applications/upload")
                        .file(huge)
                        .param("name", "Sara")
                        .param("email", "sara@example.com"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("CV_TOO_LARGE"));
    }

    private static byte[] createMinimalDocx(String line1, String line2) throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:body>"
                + "<w:p><w:r><w:t>" + line1 + "</w:t></w:r></w:p>"
                + "<w:p><w:r><w:t>" + line2 + "</w:t></w:r></w:p>"
                + "</w:body></w:document>";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write(xml.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return out.toByteArray();
    }

    private static byte[] createFlatePdf(String text) throws Exception {
        String content = "BT (" + text + ") Tj ET";
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (DeflaterOutputStream deflater = new DeflaterOutputStream(compressed)) {
            deflater.write(content.getBytes(StandardCharsets.ISO_8859_1));
        }
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        pdf.write("%PDF-1.4\n1 0 obj\n<< /Filter /FlateDecode >>\nstream\n".getBytes(StandardCharsets.ISO_8859_1));
        pdf.write(compressed.toByteArray());
        pdf.write("\nendstream\nendobj\n%%EOF".getBytes(StandardCharsets.ISO_8859_1));
        return pdf.toByteArray();
    }
}
