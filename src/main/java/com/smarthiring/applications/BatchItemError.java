package com.smarthiring.applications;

/**
 * Per-item rejection entry in Route 8 batch response.
 */
public record BatchItemError(
        int index,
        String code
) {
    public static BatchItemError of(int index, ApplicationErrorCode errorCode) {
        return new BatchItemError(index, errorCode.code());
    }
}
