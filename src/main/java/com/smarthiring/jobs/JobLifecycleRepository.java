package com.smarthiring.jobs;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
class JobLifecycleRepository {
    private final JdbcTemplate jdbc;

    JobLifecycleRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    boolean closeJob(long jobId) {
        int updated = jdbc.update("""
                UPDATE jobs
                SET status = 'CLOSED',
                    updated_at = CURRENT_TIMESTAMP
                WHERE job_id = ?
                """, jobId);
        return updated == 1;
    }

    Optional<DeletedJobRecord> deleteJob(long jobId) {
        List<Long> existing = jdbc.query(
                "SELECT job_id FROM jobs WHERE job_id = ? FOR UPDATE",
                (rs, rowNum) -> rs.getLong("job_id"),
                jobId
        );
        if (existing.isEmpty()) {
            return Optional.empty();
        }
        List<String> applicationIds = jdbc.queryForList(
                "SELECT application_id FROM applications WHERE job_id = ?",
                String.class,
                jobId
        );
        jdbc.update("DELETE FROM jobs WHERE job_id = ?", jobId);
        return Optional.of(new DeletedJobRecord(jobId, List.copyOf(applicationIds)));
    }

    record DeletedJobRecord(long jobId, List<String> applicationIds) {
    }
}
