package com.smarthiring.jobs;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;

public record JobViewResponse(
        @JsonProperty("job_id") long jobId,
        String title,
        String description,
        String location,
        boolean remote,
        @JsonProperty("required_skills") List<CreateJobRequest.Skill> requiredSkills,
        @JsonProperty("nice_to_have_skills") List<String> niceToHaveSkills,
        @JsonProperty("min_years_experience") BigDecimal minYearsExperience,
        @JsonProperty("min_education") String minEducation,
        CreateJobRequest.Weights weights,
        @JsonProperty("top_n") int topN,
        @JsonProperty("blind_review") boolean blindReview,
        @JsonProperty("closes_at") String closesAt,
        String status,
        int version,
        Counters counters,
        @JsonProperty("change_seq") long changeSeq,
        @JsonProperty("created_at") String createdAt,
        @JsonProperty("updated_at") String updatedAt
) {
    public record Counters(
            long received,
            long scored,
            @JsonProperty("knocked_out") long knockedOut,
            long shortlisted
    ) {
    }
}
