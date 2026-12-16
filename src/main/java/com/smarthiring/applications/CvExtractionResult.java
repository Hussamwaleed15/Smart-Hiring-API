package com.smarthiring.applications;

public record CvExtractionResult(
        boolean readable,
        String extractedText,
        String failureReason
) {
    public static CvExtractionResult readable(String text) {
        return new CvExtractionResult(true, text, null);
    }

    public static CvExtractionResult unreadable(String reason) {
        return new CvExtractionResult(false, null, reason);
    }
}
