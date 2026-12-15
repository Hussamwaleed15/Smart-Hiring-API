package com.smarthiring.ranking;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Component score breakdown returned when {@code include=breakdown} is requested.
 */
public record ScoreBreakdown(
        double skills,
        double experience,
        double education,
        @JsonProperty("text_similarity") double textSimilarity
) {}
