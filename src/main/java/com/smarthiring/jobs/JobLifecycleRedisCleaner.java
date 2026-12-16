package com.smarthiring.jobs;

import java.util.List;

public interface JobLifecycleRedisCleaner {
    void markClosed(long jobId);

    void deleteJobData(long jobId, List<String> applicationIds);
}
