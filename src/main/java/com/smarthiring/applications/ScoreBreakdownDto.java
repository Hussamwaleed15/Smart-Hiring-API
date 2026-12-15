package com.smarthiring.applications;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * Component score breakdown returned in Route 9 ApplicationView when scored.
 */
public record ScoreBreakdownDto(
        BigDecimal skills,
        BigDecimal experience,
        BigDecimal education,
        @JsonProperty("text_similarity") BigDecimal textSimilarity
) {
}
