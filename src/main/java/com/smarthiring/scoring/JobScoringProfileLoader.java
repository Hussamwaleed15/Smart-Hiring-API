package com.smarthiring.scoring;

import java.util.Optional;

public interface JobScoringProfileLoader {
    Optional<JobScoringProfile> load(long jobId);
}
