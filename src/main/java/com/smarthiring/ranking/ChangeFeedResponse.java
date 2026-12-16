package com.smarthiring.ranking;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

public record ChangeFeedResponse(
        @JsonProperty("job_id") long jobId,
        @JsonProperty("next_seq") long nextSeq,
        boolean truncated,
        List<JsonNode> changes
) {
    public ChangeFeedResponse {
        changes = changes == null ? List.of() : List.copyOf(changes);
    }
}
