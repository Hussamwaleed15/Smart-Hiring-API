package com.smarthiring.jobs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
class UpdateJobRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    UpdateJobRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.mapper = new ObjectMapper();
    }

    Optional<StoredJob> findForUpdate(long jobId) {
        List<StoredJob> rows = jdbc.query("""
                SELECT job_id, title, description, location, remote,
                       requirements::text AS requirements_json,
                       weights::text AS weights_json,
                       top_n, blind_review, closes_at, version
                FROM jobs
                WHERE job_id = ?
                FOR UPDATE
                """, (rs, rowNum) -> mapRow(rs), jobId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    void update(StoredJob job) {
        jdbc.update("""
                UPDATE jobs
                SET title = ?,
                    description = ?,
                    location = ?,
                    remote = ?,
                    requirements = CAST(? AS jsonb),
                    weights = CAST(? AS jsonb),
                    top_n = ?,
                    blind_review = ?,
                    closes_at = ?,
                    version = ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE job_id = ?
                """,
                job.title(),
                job.description(),
                job.location(),
                job.remote(),
                encodeJson(job.requirements()),
                encodeJson(job.weights()),
                job.topN(),
                job.blindReview(),
                job.closesAt(),
                job.version(),
                job.jobId()
        );
    }

    private StoredJob mapRow(ResultSet rs) throws SQLException {
        return new StoredJob(
                rs.getLong("job_id"),
                rs.getString("title"),
                rs.getString("description"),
                rs.getString("location"),
                rs.getBoolean("remote"),
                decodeJson(rs.getString("requirements_json"), CreateJobRequest.Requirements.class),
                decodeJson(rs.getString("weights_json"), CreateJobRequest.Weights.class),
                rs.getInt("top_n"),
                rs.getBoolean("blind_review"),
                rs.getObject("closes_at", OffsetDateTime.class),
                rs.getInt("version")
        );
    }

    private String encodeJson(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("could not encode job update", ex);
        }
    }

    private <T> T decodeJson(String raw, Class<T> type) {
        try {
            return mapper.readValue(raw, type);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("could not decode stored job", ex);
        }
    }

    record StoredJob(
            long jobId,
            String title,
            String description,
            String location,
            boolean remote,
            CreateJobRequest.Requirements requirements,
            CreateJobRequest.Weights weights,
            int topN,
            boolean blindReview,
            OffsetDateTime closesAt,
            int version
    ) {
    }
}
