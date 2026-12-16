package com.smarthiring.applications;

public interface ApplicationJobGuard {
    JobEligibilitySnapshot requireOpenJob(long jobId);
}
