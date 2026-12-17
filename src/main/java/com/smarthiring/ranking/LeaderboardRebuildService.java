package com.smarthiring.ranking;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

/**
 * Durable rebuild service: reconstructs the ephemeral Redis leaderboard
 * and counters directly from authoritative PostgreSQL tables.
 */
public class LeaderboardRebuildService {

    /**
     * The contract's jobs table has no change_seq column. The durable event
     * high-water mark currently available in PostgreSQL is MAX(job_changes.seq).
     * Note: because the contract excludes some high-volume event types from
     * job_changes, this value is not guaranteed to equal the last sequence ever
     * emitted; replay/sequence continuity needs a separate contract decision.
     */
    private static final String JOB_METADATA_SQL = """
            SELECT j.job_id, j.version, j.blind_review,
                   GREATEST(j.change_seq, COALESCE(MAX(c.seq), 0))
                     + COALESCE((SELECT SUM(COALESCE(a.scored_version, 0)) FROM applications a
                                 WHERE a.job_id = j.job_id), 0) AS change_seq
            FROM jobs j
            LEFT JOIN job_changes c ON c.job_id = j.job_id
            WHERE j.job_id = ?
            GROUP BY j.job_id, j.version, j.blind_review, j.change_seq
            """;

    private final JdbcTemplate jdbcTemplate;
    private final LeaderboardRepository leaderboardRepository;
    private final ObjectMapper objectMapper;

    public LeaderboardRebuildService(
            JdbcTemplate jdbcTemplate,
            LeaderboardRepository leaderboardRepository,
            ObjectMapper objectMapper
    ) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
        this.leaderboardRepository = Objects.requireNonNull(leaderboardRepository, "leaderboardRepository must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    /**
     * Rebuilds the leaderboard for a specific job from PostgreSQL into Redis.
     */
    public void rebuildJob(long jobId) {
        JobProjectionMetadata metadata = fetchJobMetadata(jobId);
        List<RankedApplicationRecord> records = fetchScoredApplications(jobId);
        leaderboardRepository.rebuildLeaderboard(metadata, records);
    }

    /**
     * Rebuilds all open and closed jobs currently in PostgreSQL.
     */
    public void rebuildAllJobs() {
        String sql = "SELECT job_id FROM jobs ORDER BY job_id";
        List<Long> jobIds = jdbcTemplate.queryForList(sql, Long.class);
        for (Long jobId : jobIds) {
            rebuildJob(jobId);
        }
    }

    private JobProjectionMetadata fetchJobMetadata(long jobId) {
        List<JobProjectionMetadata> list = jdbcTemplate.query(JOB_METADATA_SQL, (rs, rowNum) -> {
            long actualJobId = rs.getLong("job_id");
            int version = rs.getInt("version");
            long changeSeq = rs.getLong("change_seq");
            boolean blindReview = rs.getBoolean("blind_review");
            return new JobProjectionMetadata(actualJobId, version, changeSeq, blindReview, 0, 0, 0);
        }, jobId);

        if (list.isEmpty()) {
            throw new JobNotFoundException(jobId);
        }
        JobProjectionMetadata base = list.get(0);

        String countsSql = """
                SELECT
                    COUNT(*) AS total_received,
                    COUNT(*) FILTER (WHERE processing_status = 'SCORED') AS total_scored,
                    COUNT(*) FILTER (WHERE knocked_out = TRUE) AS total_knocked_out
                FROM applications
                WHERE job_id = ?
                """;

        return jdbcTemplate.queryForObject(countsSql, (rs, rowNum) -> new JobProjectionMetadata(
                jobId,
                base.version(),
                base.changeSeq(),
                base.blindReview(),
                rs.getLong("total_received"),
                rs.getLong("total_scored"),
                rs.getLong("total_knocked_out")
        ), jobId);
    }

    private List<RankedApplicationRecord> fetchScoredApplications(long jobId) {
        String sql = """
                SELECT
                    application_id, job_id, name, score, applied_at, decision,
                    scored_version, knocked_out, skills, breakdown, matched_skills, missing_skills
                FROM applications
                WHERE job_id = ? AND processing_status = 'SCORED'
                ORDER BY score DESC, applied_at ASC, application_id ASC
                """;

        return jdbcTemplate.query(sql, new ApplicationRowMapper(objectMapper), jobId);
    }

    static final class ApplicationRowMapper implements RowMapper<RankedApplicationRecord> {
        private final ObjectMapper objectMapper;

        public ApplicationRowMapper(ObjectMapper objectMapper) {
            this.objectMapper = objectMapper;
        }

        @Override
        public RankedApplicationRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
            String appId = rs.getString("application_id");
            long jobId = rs.getLong("job_id");
            String name = rs.getString("name");
            BigDecimal score = rs.getBigDecimal("score");
            if (score == null) {
                throw new SQLException("SCORED application has null score: " + appId);
            }
            Timestamp ts = rs.getTimestamp("applied_at");
            if (ts == null) {
                throw new SQLException("Application has null applied_at: " + appId);
            }
            Instant appliedAt = ts.toInstant();
            Decision decision = Decision.fromStoredValue(rs.getString("decision"));
            int scoredVersion = rs.getInt("scored_version");
            boolean knockedOut = rs.getBoolean("knocked_out");

            Set<String> skills = extractArrayAsSet(rs.getArray("skills"));
            List<String> matched = extractArrayAsList(rs.getArray("matched_skills"));
            List<String> missing = extractArrayAsList(rs.getArray("missing_skills"));

            ScoreBreakdown breakdown = null;
            String breakdownStr = rs.getString("breakdown");
            if (breakdownStr != null && !breakdownStr.isBlank()) {
                try {
                    breakdown = objectMapper.readValue(breakdownStr, ScoreBreakdown.class);
                } catch (Exception ignored) {}
            }

            return new RankedApplicationRecord(
                    appId, jobId, name, score, appliedAt, decision, scoredVersion,
                    knockedOut, skills, breakdown, matched, missing
            );
        }

        private Set<String> extractArrayAsSet(Array array) throws SQLException {
            List<String> values = extractArrayAsList(array);
            return Collections.unmodifiableSet(new LinkedHashSet<>(values));
        }

        private List<String> extractArrayAsList(Array array) throws SQLException {
            if (array == null) {
                return List.of();
            }
            try {
                Object raw = array.getArray();
                if (raw == null) {
                    return List.of();
                }
                if (!(raw instanceof Object[] values)) {
                    throw new SQLException("Expected a SQL text array but received " + raw.getClass().getName());
                }
                List<String> result = new ArrayList<>(values.length);
                for (Object value : values) {
                    if (value == null) {
                        continue;
                    }
                    if (!(value instanceof String text)) {
                        throw new SQLException("Expected text array element but received " + value.getClass().getName());
                    }
                    result.add(text);
                }
                return List.copyOf(result);
            } finally {
                array.free();
            }
        }
    }
}
