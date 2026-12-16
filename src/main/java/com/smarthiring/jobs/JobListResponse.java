package com.smarthiring.jobs;

import java.util.List;

public record JobListResponse(
        long total,
        int limit,
        int offset,
        List<JobViewResponse> jobs
) {
}
