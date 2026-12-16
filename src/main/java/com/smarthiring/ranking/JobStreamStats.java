package com.smarthiring.ranking;

import com.fasterxml.jackson.annotation.JsonProperty;

public record JobStreamStats(
        long received,
        long scored,
        long queued,
        @JsonProperty("per_sec") double perSec
) {
}
