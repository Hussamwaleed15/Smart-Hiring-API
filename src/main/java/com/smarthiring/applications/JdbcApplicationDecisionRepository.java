package com.smarthiring.applications;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public class JdbcApplicationDecisionRepository implements ApplicationDecisionRepository {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public JdbcApplicationDecisionRepository(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    @Override
    @Transactional
    public Optional<DecisionTarget> updateDecision(String applicationId, ApplicationDecision decision, String note) {
        List<ExistingRow> existing = jdbcTemplate.query(
                "SELECT job_id, decision FROM applications WHERE application_id = ?",
                (rs, rowNum) -> new ExistingRow(rs.getLong("job_id"), ApplicationDecision.valueOf(rs.getString("decision"))),
                applicationId
        );
        if (existing.isEmpty()) {
            return Optional.empty();
        }
        ExistingRow row = existing.get(0);
        jdbcTemplate.update(
                "UPDATE applications SET decision = ?, decision_note = ? WHERE application_id = ?",
                decision.name(),
                note,
                applicationId
        );
        return Optional.of(new DecisionTarget(applicationId, row.jobId(), row.decision(), decision));
    }

    @Override
    @Transactional
    public long recordDecisionChange(long jobId, String applicationId, ApplicationDecision decision, Instant timestamp) {
        return recordDecisionChange(jobId, applicationId, decision, timestamp, null);
    }

    @Override
    @Transactional
    public long recordDecisionChange(long jobId, String applicationId, ApplicationDecision decision, Instant timestamp,
                                     Long reservedSeq) {
        long seq;
        if (reservedSeq != null) {
            // Sequence already reserved in the shared Redis counter: keep PostgreSQL's high-water mark in step.
            jdbcTemplate.update(
                    "UPDATE jobs SET change_seq = GREATEST(change_seq, ?), updated_at = ? WHERE job_id = ?",
                    reservedSeq,
                    Timestamp.from(timestamp),
                    jobId
            );
            seq = reservedSeq;
        } else {
            Long nextSeq = jdbcTemplate.queryForObject(
                    "UPDATE jobs SET change_seq = change_seq + 1, updated_at = ? WHERE job_id = ? RETURNING change_seq",
                    Long.class,
                    Timestamp.from(timestamp),
                    jobId
            );
            seq = nextSeq == null ? 1L : nextSeq;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("application_id", applicationId);
        payload.put("decision", decision.name());
        String payloadJson = toJson(payload);

        jdbcTemplate.update(
                "INSERT INTO job_changes (job_id, seq, type, payload, ts) VALUES (?, ?, 'DECISION_CHANGED', ?::jsonb, ?) "
                        + "ON CONFLICT (job_id, seq) DO NOTHING",
                jobId,
                seq,
                payloadJson,
                Timestamp.from(timestamp)
        );
        return seq;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize decision change payload", e);
        }
    }

    private record ExistingRow(long jobId, ApplicationDecision decision) {
    }
}
