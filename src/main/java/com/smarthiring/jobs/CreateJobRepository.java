package com.smarthiring.jobs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class CreateJobRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    CreateJobRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.mapper = new ObjectMapper();
    }

    boolean insert(CreateJobRequest job) {
        return jdbc.update("""
                INSERT INTO jobs (job_id, title, description, location, remote, requirements,
                                  weights, top_n, blind_review, closes_at)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, ?)
                ON CONFLICT ON CONSTRAINT jobs_pkey DO NOTHING
                """, job.jobId(), job.title(), job.description(), job.location(), job.remote(),
                json(job.requirements()), json(job.weights()), job.topN(), job.blindReview(), job.closesAt()) == 1;
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("could not encode resolved job", exception);
        }
    }
}
