package com.smarthiring.scoring;

import com.smarthiring.messaging.ApplicationMessage;
import com.smarthiring.messaging.Candidate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Array;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class JdbcRescoreApplicationSource implements RescoreApplicationSource {
    private final JdbcTemplate jdbcTemplate;

    public JdbcRescoreApplicationSource(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
    }

    @Override
    public Optional<Integer> findCurrentJobVersion(long jobId) {
        List<Integer> versions = jdbcTemplate.query(
                "SELECT version FROM jobs WHERE job_id = ?",
                (rs, rowNum) -> rs.getInt("version"),
                jobId
        );
        return versions.isEmpty() ? Optional.empty() : Optional.of(versions.get(0));
    }

    @Override
    public List<ApplicationMessage> loadApplicationsForJob(long jobId) {
        return jdbcTemplate.query(
                "SELECT application_id, job_id, name, email, phone, location, cv_text, skills, years_experience, education, applied_at FROM applications WHERE job_id = ? ORDER BY applied_at ASC, application_id ASC",
                (rs, rowNum) -> {
                    String appId = rs.getString("application_id");
                    String name = rs.getString("name");
                    String email = rs.getString("email");
                    String phone = rs.getString("phone");
                    String location = rs.getString("location");
                    String cvText = rs.getString("cv_text");
                    Array skillsArr = rs.getArray("skills");
                    List<String> skills = skillsArr == null
                            ? List.of()
                            : Arrays.asList((String[]) skillsArr.getArray());
                    double years = rs.getDouble("years_experience");
                    String education = rs.getString("education");
                    Timestamp appliedTs = rs.getTimestamp("applied_at");
                    Instant appliedAt = appliedTs == null ? Instant.now() : appliedTs.toInstant();
                    return new ApplicationMessage(
                            appId,
                            jobId,
                            new Candidate(name, email, phone, location),
                            cvText,
                            skills,
                            years,
                            education,
                            appliedAt,
                            Instant.now()
                    );
                },
                jobId
        );
    }

    @Override
    public void recordRescoreCompleted(long jobId, int version) {
        Long nextSeq = jdbcTemplate.queryForObject(
                "UPDATE jobs SET change_seq = change_seq + 1, updated_at = CURRENT_TIMESTAMP WHERE job_id = ? RETURNING change_seq",
                Long.class,
                jobId
        );
        if (nextSeq != null) {
            String payload = "{\"version\":" + version + "}";
            jdbcTemplate.update(
                    "INSERT INTO job_changes (job_id, seq, type, payload) VALUES (?, ?, 'RESCORE_COMPLETED', CAST(? AS jsonb))",
                    jobId,
                    nextSeq,
                    payload
            );
        }
    }
}
