package com.smarthiring.scoring;

import com.smarthiring.applications.ResolvedApplicationProfile;

public interface ScoringResultSink {
    boolean shouldSkipVersion(String applicationId, int jobVersion);

    void accept(JobScoringProfile job, ResolvedApplicationProfile profile, ScoringOutcome outcome);
}
