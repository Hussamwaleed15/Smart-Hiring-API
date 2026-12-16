package com.smarthiring.ranking;

import java.util.Optional;

public interface JobAnalyticsRepository {

    Optional<JobStatsResponse> loadJobStats(long jobId);

    void reconcileJobAnalytics(long jobId);
}
