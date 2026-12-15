package com.smarthiring.applications;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Deterministic validation rules for Smart Hiring API routes 6–9.
 * Maps boundary, format, and contract violations to exact HTTP statuses and error codes.
 */
public final class ApplicationContractValidator {
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+$"
    );

    private static final Map<String, String> EXTENSION_TO_MIME = Map.of(
            ".pdf", "application/pdf",
            ".docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            ".txt", "text/plain"
    );

    private ApplicationContractValidator() {
    }

    public static void validateSingleSubmission(ApplicationSubmissionRequest request) {
        if (request == null) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_BODY,
                    "application body must not be null"
            );
        }
        validateOptionalApplicationId(request.applicationId());
        validateCandidate(request.candidate());
        validateCvText(request.cvText());
        validateOptionalSkills(request.skills());
        validateOptionalExperience(request.yearsExperience());
        validateOptionalEducation(request.education());
        if (request.submittedAt() != null) {
            ApplicationTimestampParser.parseUtc(request.submittedAt());
        }
    }

    public static void validateUploadRequest(ApplicationUploadRequest request) {
        if (request == null) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_BODY,
                    "upload request must not be null"
            );
        }
        if (request.fileSizeBytes() <= 0) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_APPLICATION,
                    "cv file must not be empty"
            );
        }
        if (request.fileSizeBytes() > ApplicationLimits.CV_FILE_MAX_BYTES) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.CV_TOO_LARGE,
                    "cv file exceeds 5 MB limit"
            );
        }
        validateUploadFileType(request.fileName(), request.contentType());
        validateOptionalApplicationId(request.applicationId());
        validateCandidate(new CandidateDto(
                request.name(),
                request.email(),
                request.phone(),
                request.location()
        ));
    }

    public static void validateBatchRequest(BatchApplicationRequest request, long bodySizeBytes) {
        if (bodySizeBytes > ApplicationLimits.BATCH_MAX_BODY_BYTES) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.BATCH_TOO_LARGE,
                    "batch request body exceeds 20 MB limit"
            );
        }
        if (request == null || request.applications() == null) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_BODY,
                    "applications array is required"
            );
        }
        int size = request.applications().size();
        if (size < ApplicationLimits.BATCH_MIN_SIZE) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_APPLICATION,
                    "applications array must contain at least 1 application"
            );
        }
        if (size > ApplicationLimits.BATCH_MAX_SIZE) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.BATCH_TOO_LARGE,
                    "batch exceeds maximum of 1000 applications"
            );
        }
    }

    public static void validateApplicationView(ApplicationViewResponse view) {
        if (view == null) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_BODY,
                    "application view must not be null"
            );
        }
        validateRequiredApplicationId(view.applicationId());
        validateCandidate(view.candidate());
        if (view.processingStatus() == null) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_APPLICATION,
                    "processing_status is required"
            );
        }
        if (view.decision() == null) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_APPLICATION,
                    "decision is required"
            );
        }
        if (view.jobVersion() < 1) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_APPLICATION,
                    "job_version must be >= 1"
            );
        }
        if (view.processingStatus() == ProcessingStatus.QUEUED || view.processingStatus() == ProcessingStatus.FAILED) {
            if (view.score() != null || view.rank() != null || view.breakdown() != null
                    || view.scoredAt() != null || view.scoredVersion() != null) {
                throw new ApplicationContractException(
                        ApplicationErrorCode.INVALID_APPLICATION,
                        "QUEUED or FAILED applications must have null score, rank, breakdown, scored_version, and scored_at"
                );
            }
        } else {
            if (view.score() == null || view.scoredVersion() == null || view.scoredAt() == null) {
                throw new ApplicationContractException(
                        ApplicationErrorCode.INVALID_APPLICATION,
                        "SCORED applications must include score, scored_version, and scored_at"
                );
            }
            if (view.score().compareTo(ApplicationLimits.MIN_SCORE) < 0
                    || view.score().compareTo(ApplicationLimits.MAX_SCORE) > 0) {
                throw new ApplicationContractException(
                        ApplicationErrorCode.INVALID_APPLICATION,
                        "score must be between 0 and 100"
                );
            }
            if (view.knockedOut() && view.rank() != null) {
                throw new ApplicationContractException(
                        ApplicationErrorCode.INVALID_APPLICATION,
                        "knocked_out applications must have null rank"
                );
            }
        }
    }

    public static String normalizeEmail(String rawEmail) {
        validateEmail(rawEmail);
        return rawEmail.trim().toLowerCase(Locale.ROOT);
    }

    private static void validateOptionalApplicationId(String applicationId) {
        if (applicationId == null) {
            return;
        }
        validateRequiredApplicationId(applicationId);
    }

    private static void validateRequiredApplicationId(String applicationId) {
        if (applicationId == null || applicationId.isBlank() || containsNullByte(applicationId)) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_APPLICATION,
                    "application_id must not be blank or contain NUL bytes"
            );
        }
        if (codePointLength(applicationId) > ApplicationLimits.APPLICATION_ID_MAX_LENGTH) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_APPLICATION,
                    "application_id exceeds 64 characters"
            );
        }
    }

    private static void validateCandidate(CandidateDto candidate) {
        if (candidate == null) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_APPLICATION,
                    "candidate is required"
            );
        }
        if (candidate.name() == null || candidate.name().isBlank() || containsNullByte(candidate.name())) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_APPLICATION,
                    "candidate.name is required"
            );
        }
        String trimmedName = candidate.name().trim();
        int nameLength = codePointLength(trimmedName);
        if (nameLength < ApplicationLimits.CANDIDATE_NAME_MIN_LENGTH
                || nameLength > ApplicationLimits.CANDIDATE_NAME_MAX_LENGTH) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_APPLICATION,
                    "candidate.name must be 1 to 120 characters"
            );
        }
        validateEmail(candidate.email());
        if (candidate.phone() != null
                && (containsNullByte(candidate.phone())
                || codePointLength(candidate.phone()) > ApplicationLimits.CANDIDATE_PHONE_MAX_LENGTH)) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_APPLICATION,
                    "candidate.phone exceeds 40 characters or contains NUL bytes"
            );
        }
        if (candidate.location() != null
                && (containsNullByte(candidate.location())
                || codePointLength(candidate.location()) > ApplicationLimits.CANDIDATE_LOCATION_MAX_LENGTH)) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_APPLICATION,
                    "candidate.location exceeds 120 characters or contains NUL bytes"
            );
        }
    }

    private static void validateEmail(String email) {
        if (email == null || email.isBlank() || containsNullByte(email)) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_EMAIL,
                    "candidate.email is required"
            );
        }
        String trimmed = email.trim();
        if (codePointLength(trimmed) > ApplicationLimits.CANDIDATE_EMAIL_MAX_LENGTH
                || !EMAIL_PATTERN.matcher(trimmed).matches()) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_EMAIL,
                    "candidate.email is not a valid email address"
            );
        }
    }

    private static void validateCvText(String cvText) {
        if (cvText == null || cvText.isBlank() || containsNullByte(cvText)) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_APPLICATION,
                    "cv_text is required"
            );
        }
        if (codePointLength(cvText) > ApplicationLimits.CV_TEXT_MAX_LENGTH) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.CV_TOO_LARGE,
                    "cv_text exceeds 100000 characters"
            );
        }
    }

    private static void validateOptionalSkills(List<String> skills) {
        if (skills == null) {
            return;
        }
        for (String skill : skills) {
            if (skill == null || skill.isBlank() || containsNullByte(skill)) {
                throw new ApplicationContractException(
                        ApplicationErrorCode.INVALID_SKILLS,
                        "skills must not contain null, blank, or NUL-byte entries"
                );
            }
        }
    }

    private static void validateOptionalExperience(BigDecimal yearsExperience) {
        if (yearsExperience == null) {
            return;
        }
        if (yearsExperience.compareTo(ApplicationLimits.MIN_YEARS_EXPERIENCE) < 0
                || yearsExperience.compareTo(ApplicationLimits.MAX_YEARS_EXPERIENCE) > 0) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_EXPERIENCE,
                    "years_experience must be between 0 and 60"
            );
        }
    }

    private static void validateOptionalEducation(String education) {
        if (education == null) {
            return;
        }
        if (EducationLevel.parse(education).isEmpty()) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_EDUCATION,
                    "education must be one of NONE, HIGH_SCHOOL, BACHELOR, MASTER, PHD"
            );
        }
    }

    private static void validateUploadFileType(String fileName, String contentType) {
        String normalizedMime = normalizeMimeType(contentType);
        String extension = extractExtension(fileName);
        if (normalizedMime == null || !ApplicationLimits.ALLOWED_CV_CONTENT_TYPES.contains(normalizedMime)) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.UNSUPPORTED_CV_TYPE,
                    "cv file must be PDF, DOCX, or TXT"
            );
        }
        if (extension == null || !ApplicationLimits.ALLOWED_CV_EXTENSIONS.contains(extension)) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.UNSUPPORTED_CV_TYPE,
                    "cv filename extension must be .pdf, .docx, or .txt"
            );
        }
        String expectedMime = EXTENSION_TO_MIME.get(extension);
        if (!normalizedMime.equals(expectedMime)) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.UNSUPPORTED_CV_TYPE,
                    "cv content type does not match file extension"
            );
        }
    }

    private static String normalizeMimeType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return null;
        }
        int semicolon = contentType.indexOf(';');
        String base = semicolon >= 0 ? contentType.substring(0, semicolon) : contentType;
        return base.trim().toLowerCase(Locale.ROOT);
    }

    private static String extractExtension(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return null;
        }
        String trimmed = fileName.trim().toLowerCase(Locale.ROOT);
        int dot = trimmed.lastIndexOf('.');
        if (dot < 0 || dot == trimmed.length() - 1) {
            return null;
        }
        return trimmed.substring(dot);
    }

    private static boolean containsNullByte(String value) {
        return value.indexOf('\0') >= 0;
    }

    private static int codePointLength(String value) {
        return value.codePointCount(0, value.length());
    }
}
