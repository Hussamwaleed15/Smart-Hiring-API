package com.smarthiring.messaging;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/** The {@code candidate} object of an application. Name and e-mail are required, the rest is optional. */
public record Candidate(
        @JsonProperty("name") String name,
        @JsonProperty("email") String email,
        @JsonProperty("phone") String phone,
        @JsonProperty("location") String location) {
    public Candidate {
        Objects.requireNonNull(name, "candidate.name is required");
        Objects.requireNonNull(email, "candidate.email is required");
    }
}
