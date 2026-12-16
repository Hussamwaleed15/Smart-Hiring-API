package com.smarthiring.applications;

public interface ApplicationDeduplicationStore {
    EmailReservationStatus reserve(long jobId, String normalizedEmail, String applicationId);

    void releaseReservation(long jobId, String normalizedEmail, String applicationId);

    void writeQueuedStub(QueuedApplicationStub stub);

    void rollbackQueuedStub(long jobId, String applicationId);
}
