package com.smarthiring.scoring;

import com.smarthiring.messaging.ApplicationMessage;

import java.util.List;
import java.util.Optional;

public interface RescoreApplicationSource {
    Optional<Integer> findCurrentJobVersion(long jobId);

    List<ApplicationMessage> loadApplicationsForJob(long jobId);

    void recordRescoreCompleted(long jobId, int version);

    default void recordRescoreCompleted(long jobId, int version, int rescored) {
        recordRescoreCompleted(jobId, version);
    }
}
