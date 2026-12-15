package com.smarthiring.applications;

/**
 * Asynchronous pipeline state of an application.
 */
public enum ProcessingStatus {
    QUEUED,
    SCORED,
    FAILED
}
