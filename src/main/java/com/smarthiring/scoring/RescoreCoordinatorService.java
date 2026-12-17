package com.smarthiring.scoring;

import com.smarthiring.applications.ApplicationContractException;
import com.smarthiring.applications.ApplicationErrorCode;
import com.smarthiring.applications.ApplicationEventPublisher;
import com.smarthiring.jobs.RescoreEventPublisher;
import com.smarthiring.messaging.ApplicationMessage;
import com.smarthiring.messaging.RescoreMessage;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class RescoreCoordinatorService {
    private final RescoreApplicationSource applicationSource;
    private final ApplicationEventPublisher applicationPublisher;
    private final RescoreEventPublisher rescoreEventPublisher;

    public RescoreCoordinatorService(
            RescoreApplicationSource applicationSource,
            ApplicationEventPublisher applicationPublisher,
            RescoreEventPublisher rescoreEventPublisher
    ) {
        this.applicationSource = Objects.requireNonNull(applicationSource, "applicationSource must not be null");
        this.applicationPublisher = Objects.requireNonNull(applicationPublisher, "applicationPublisher must not be null");
        this.rescoreEventPublisher = Objects.requireNonNull(rescoreEventPublisher, "rescoreEventPublisher must not be null");
    }

    public ForceRescoreResponse triggerForceRescore(long jobId) {
        if (jobId <= 0) {
            throw new ApplicationContractException(ApplicationErrorCode.JOB_NOT_FOUND, "job not found");
        }
        Optional<Integer> currentVersion = applicationSource.findCurrentJobVersion(jobId);
        if (currentVersion.isEmpty()) {
            throw new ApplicationContractException(ApplicationErrorCode.JOB_NOT_FOUND, "job not found");
        }
        int version = currentVersion.get();
        try {
            rescoreEventPublisher.publish(jobId, version);
        } catch (RuntimeException exception) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.UNAVAILABLE,
                    "kafka unavailable",
                    exception
            );
        }
        return ForceRescoreResponse.accepted(jobId, version);
    }

    public int handleRescoreEvent(RescoreMessage message) {
        if (message == null) {
            return 0;
        }
        long jobId = message.jobId();
        long requestedVersion = message.version();

        Optional<Integer> currentVersion = applicationSource.findCurrentJobVersion(jobId);
        if (currentVersion.isEmpty() || currentVersion.get() > requestedVersion) {
            return 0;
        }

        List<ApplicationMessage> applications = applicationSource.loadApplicationsForJob(jobId);
        for (ApplicationMessage application : applications) {
            applicationPublisher.publish(application);
        }
        applicationSource.recordRescoreCompleted(jobId, currentVersion.get(), applications.size());
        return applications.size();
    }
}
