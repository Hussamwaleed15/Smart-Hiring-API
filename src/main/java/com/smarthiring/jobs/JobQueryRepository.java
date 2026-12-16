package com.smarthiring.jobs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

@Repository
class JobQueryRepository {
    private static final String SELECT_JOB_WITH_COUNTERS = """
            SELECT j.job_id,
                   j.title,
                   j.description,
                   j.location,
                   j.remote,
                   j.requirements::text AS requirements_json,
                   j.weights::text AS weights_json,
                   j.top_n,
                   j.blind_review,
                   j.status,
                   j.version,
                   j.change_seq,
                   j.closes_at,
                   j.created_at,
                   j.updated_at,
                   COALESCE(a.received, 0) AS received,
                   COALESCE(a.scored, 0) AS scored,
                   COALESCE(a.knocked_out, 0) AS knocked_out,
                   COALESCE(a.shortlisted, 0) AS shortlisted
            FROM jobs j
            LEFT JOIN (
                SELECT job_id,
                       COUNT(*) AS received,
                       COUNT(*) FILTER (WHERE processing_status = 'SCORED') AS scored,
                       COUNT(*) FILTER (WHERE knocked_out = TRUE) AS knocked_out,
                       COUNT(*) FILTER (WHERE decision = 'SHORTLISTED') AS shortlisted
                FROM applications
                GROUP BY job_id
            ) a ON a.job_id = j.job_id
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    JobQueryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.mapper = new ObjectMapper();
    }

    long countByStatus(String statusFilter) {
        if ("ALL".equals(statusFilter)) {
            Long total = jdbc.queryForObject("SELECT COUNT(*) FROM jobs", Long.class);
            return total == null ? 0L : total;
        }
        Long total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM jobs WHERE status = ?",
                Long.class,
                statusFilter
        );
        return total == null ? 0L : total;
    }

    List<JobViewResponse> listByStatus(String statusFilter, int limit, int offset) {
        if ("ALL".equals(statusFilter)) {
            return jdbc.query(
                    SELECT_JOB_WITH_COUNTERS + " ORDER BY j.job_id ASC LIMIT ? OFFSET ?",
                    (rs, rowNum) -> mapRow(rs),
                    limit,
                    offset
            );
        }
        return jdbc.query(
                SELECT_JOB_WITH_COUNTERS + " WHERE j.status = ? ORDER BY j.job_id ASC LIMIT ? OFFSET ?",
                (rs, rowNum) -> mapRow(rs),
                statusFilter,
                limit,
                offset
        );
    }

    Optional<JobViewResponse> findById(long jobId) {
        List<JobViewResponse> rows = jdbc.query(
                SELECT_JOB_WITH_COUNTERS + " WHERE j.job_id = ?",
                (rs, rowNum) -> mapRow(rs),
                jobId
        );
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    private JobViewResponse mapRow(ResultSet rs) throws SQLException {
        CreateJobRequest.Requirements requirements =
                readJson(rs.getString("requirements_json"), CreateJobRequest.Requirements.class);
        CreateJobRequest.Weights weights =
                readJson(rs.getString("weights_json"), CreateJobRequest.Weights.class);

        OffsetDateTime closesAt = rs.getObject("closes_at", OffsetDateTime.class);
        OffsetDateTime createdAt = rs.getObject("created_at", OffsetDateTime.class);
        OffsetDateTime updatedAt = rs.getObject("updated_at", OffsetDateTime.class);

        return new JobViewResponse(
                rs.getLong("job_id"),
                rs.getString("title"),
                rs.getString("description"),
                rs.getString("location"),
                rs.getBoolean("remote"),
                requirements.requiredSkills() == null ? List.of() : requirements.requiredSkills(),
                requirements.niceToHaveSkills() == null ? List.of() : requirements.niceToHaveSkills(),
                requirements.minYearsExperience(),
                requirements.minEducation(),
                weights,
                rs.getInt("top_n"),
                rs.getBoolean("blind_review"),
                formatUtc(closesAt),
                rs.getString("status"),
                rs.getInt("version"),
                new JobViewResponse.Counters(
                        rs.getLong("received"),
                        rs.getLong("scored"),
                        rs.getLong("knocked_out"),
                        rs.getLong("shortlisted")
                ),
                rs.getLong("change_seq"),
                formatUtc(createdAt),
                formatUtc(updatedAt)
        );
    }

    private <T> T readJson(String raw, Class<T> type) {
        try {
            return mapper.readValue(raw, type);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("could not decode stored job metadata", ex);
        }
    }

    private static String formatUtc(OffsetDateTime timestamp) {
        if (timestamp == null) {
            return null;
        }
        return timestamp.withOffsetSameInstant(ZoneOffset.UTC).toInstant().toString();
    }
}
