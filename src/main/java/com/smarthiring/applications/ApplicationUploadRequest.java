package com.smarthiring.applications;

/**
 * Contract metadata descriptor for Route 7 (POST /api/v1/jobs/{job_id}/applications/upload).
 * Captures the multipart form fields and CV file metadata without performing file parsing.
 */
public record ApplicationUploadRequest(
        String fileName,
        String contentType,
        long fileSizeBytes,
        String name,
        String email,
        String phone,
        String location,
        String applicationId
) {
}
