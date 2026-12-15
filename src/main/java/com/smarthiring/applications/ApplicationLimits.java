package com.smarthiring.applications;

import java.math.BigDecimal;
import java.util.Set;

/**
 * Fixed contract limits and allowed media types for application routes 6–9.
 */
public final class ApplicationLimits {
    public static final int APPLICATION_ID_MAX_LENGTH = 64;
    public static final int CANDIDATE_NAME_MIN_LENGTH = 1;
    public static final int CANDIDATE_NAME_MAX_LENGTH = 120;
    public static final int CANDIDATE_EMAIL_MAX_LENGTH = 254;
    public static final int CANDIDATE_PHONE_MAX_LENGTH = 40;
    public static final int CANDIDATE_LOCATION_MAX_LENGTH = 120;
    public static final int CV_TEXT_MAX_LENGTH = 100_000;
    public static final long CV_FILE_MAX_BYTES = 5L * 1024L * 1024L;
    public static final BigDecimal MIN_YEARS_EXPERIENCE = BigDecimal.ZERO;
    public static final BigDecimal MAX_YEARS_EXPERIENCE = BigDecimal.valueOf(60);
    public static final BigDecimal MIN_SCORE = BigDecimal.ZERO;
    public static final BigDecimal MAX_SCORE = BigDecimal.valueOf(100);
    public static final int BATCH_MIN_SIZE = 1;
    public static final int BATCH_MAX_SIZE = 1_000;
    public static final long BATCH_MAX_BODY_BYTES = 20L * 1024L * 1024L;
    public static final int BATCH_MAX_REPORTED_ERRORS = 10;

    public static final Set<String> ALLOWED_CV_CONTENT_TYPES = Set.of(
            "application/pdf",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "text/plain"
    );

    public static final Set<String> ALLOWED_CV_EXTENSIONS = Set.of(
            ".pdf",
            ".docx",
            ".txt"
    );

    private ApplicationLimits() {
    }
}
