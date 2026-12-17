package com.smarthiring.persistence;

import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Repository
public class ApplicationPersistenceRepository {
    private static final String UPSERT_APPLICATION_SQL = """
            INSERT INTO applications (
                application_id, job_id, name, email, phone, location,
                cv_text, cv_sha256, skills, years_experience, education,
                processing_status, score, breakdown, matched_skills, missing_skills,
                knocked_out, job_version, scored_version, applied_at, scored_at
            )
            SELECT
                ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?,
                ?, ?, CAST(? AS jsonb), ?, ?,
                ?, ?, ?, ?, ?
            -- A job deleted while its applications were still being scored must not break the batch
            -- (fk_applications_job): such rows are skipped atomically instead of failing the worker.
            WHERE EXISTS (SELECT 1 FROM jobs WHERE job_id = ?)
            ON CONFLICT (application_id) DO UPDATE SET
                processing_status = CASE
                    WHEN EXCLUDED.processing_status = 'SCORED'
                         AND EXCLUDED.scored_version >= COALESCE(applications.scored_version, 0)
                        THEN 'SCORED'
                    WHEN EXCLUDED.processing_status = 'FAILED'
                         AND applications.processing_status <> 'SCORED'
                        THEN 'FAILED'
                    ELSE applications.processing_status
                END,
                score = CASE
                    WHEN EXCLUDED.processing_status = 'SCORED'
                         AND EXCLUDED.scored_version >= COALESCE(applications.scored_version, 0)
                        THEN EXCLUDED.score
                    ELSE applications.score
                END,
                breakdown = CASE
                    WHEN EXCLUDED.processing_status = 'SCORED'
                         AND EXCLUDED.scored_version >= COALESCE(applications.scored_version, 0)
                        THEN EXCLUDED.breakdown
                    ELSE applications.breakdown
                END,
                matched_skills = CASE
                    WHEN EXCLUDED.processing_status = 'SCORED'
                         AND EXCLUDED.scored_version >= COALESCE(applications.scored_version, 0)
                        THEN EXCLUDED.matched_skills
                    ELSE applications.matched_skills
                END,
                missing_skills = CASE
                    WHEN EXCLUDED.processing_status = 'SCORED'
                         AND EXCLUDED.scored_version >= COALESCE(applications.scored_version, 0)
                        THEN EXCLUDED.missing_skills
                    ELSE applications.missing_skills
                END,
                knocked_out = CASE
                    WHEN EXCLUDED.processing_status = 'SCORED'
                         AND EXCLUDED.scored_version >= COALESCE(applications.scored_version, 0)
                        THEN EXCLUDED.knocked_out
                    ELSE applications.knocked_out
                END,
                scored_version = CASE
                    WHEN EXCLUDED.processing_status = 'SCORED'
                         AND EXCLUDED.scored_version >= COALESCE(applications.scored_version, 0)
                        THEN EXCLUDED.scored_version
                    ELSE applications.scored_version
                END,
                scored_at = CASE
                    WHEN EXCLUDED.processing_status = 'SCORED'
                         AND EXCLUDED.scored_version >= COALESCE(applications.scored_version, 0)
                        THEN EXCLUDED.scored_at
                    ELSE applications.scored_at
                END
            """;

    private static final String INSERT_CHANGE_SQL = """
            INSERT INTO job_changes (job_id, seq, type, payload, ts)
            VALUES (?, ?, ?, CAST(? AS jsonb), ?)
            ON CONFLICT (job_id, seq) DO NOTHING
            """;

    private static final String UPDATE_JOB_SEQ_SQL = """
            UPDATE jobs
            SET change_seq = GREATEST(change_seq, ?),
                updated_at = CURRENT_TIMESTAMP
            WHERE job_id = ?
            """;

    private final JdbcTemplate jdbc;

    public ApplicationPersistenceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public int upsertBatch(List<ApplicationWriteRecord> records) {
        if (records == null || records.isEmpty()) {
            return 0;
        }
        jdbc.batchUpdate(UPSERT_APPLICATION_SQL, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                ApplicationWriteRecord rec = records.get(i);
                ps.setString(1, rec.applicationId());
                ps.setLong(2, rec.jobId());
                ps.setString(3, rec.name());
                ps.setString(4, rec.email());
                setNullableString(ps, 5, rec.phone());
                setNullableString(ps, 6, rec.location());
                ps.setString(7, rec.cvText());
                ps.setString(8, rec.cvSha256());
                setTextArray(ps, 9, rec.skills());
                ps.setBigDecimal(10, rec.yearsExperience());
                ps.setString(11, rec.education());
                ps.setString(12, rec.processingStatus());
                if (rec.score() == null) {
                    ps.setNull(13, Types.NUMERIC);
                } else {
                    ps.setBigDecimal(13, rec.score());
                }
                setNullableString(ps, 14, rec.breakdownJson());
                setNullableTextArray(ps, 15, rec.matchedSkills());
                setNullableTextArray(ps, 16, rec.missingSkills());
                ps.setBoolean(17, rec.knockedOut());
                ps.setInt(18, rec.jobVersion());
                if (rec.scoredVersion() == null) {
                    ps.setNull(19, Types.INTEGER);
                } else {
                    ps.setInt(19, rec.scoredVersion());
                }
                ps.setObject(20, rec.appliedAt());
                if (rec.scoredAt() == null) {
                    ps.setNull(21, Types.TIMESTAMP_WITH_TIMEZONE);
                } else {
                    ps.setObject(21, rec.scoredAt());
                }
                ps.setLong(22, rec.jobId());
            }

            @Override
            public int getBatchSize() {
                return records.size();
            }
        });
        return records.size();
    }

    public int insertJobChangesBatch(List<JobChangeRecord> changes) {
        if (changes == null || changes.isEmpty()) {
            return 0;
        }
        jdbc.batchUpdate(INSERT_CHANGE_SQL, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                JobChangeRecord change = changes.get(i);
                ps.setLong(1, change.jobId());
                ps.setLong(2, change.seq());
                ps.setString(3, change.type());
                ps.setString(4, change.payloadJson());
                ps.setObject(5, change.ts());
            }

            @Override
            public int getBatchSize() {
                return changes.size();
            }
        });

        Map<Long, Long> maxSeqByJob = new HashMap<>();
        for (JobChangeRecord change : changes) {
            maxSeqByJob.merge(change.jobId(), change.seq(), Math::max);
        }
        for (Map.Entry<Long, Long> entry : maxSeqByJob.entrySet()) {
            jdbc.update(UPDATE_JOB_SEQ_SQL, entry.getValue(), entry.getKey());
        }
        return changes.size();
    }

    private static void setNullableString(PreparedStatement ps, int index, String value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, value);
        }
    }

    private static void setTextArray(PreparedStatement ps, int index, List<String> values) throws SQLException {
        String[] elements = values.toArray(String[]::new);
        Array sqlArray = ps.getConnection().createArrayOf("text", elements);
        ps.setArray(index, sqlArray);
    }

    private static void setNullableTextArray(PreparedStatement ps, int index, List<String> values) throws SQLException {
        if (values == null) {
            ps.setNull(index, Types.ARRAY);
        } else {
            setTextArray(ps, index, values);
        }
    }
}
