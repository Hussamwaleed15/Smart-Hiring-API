package com.smarthiring.applications;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

public class JdbcApplicationQueryRepository implements ApplicationQueryRepository {

    private static final String SELECT_COLUMNS = """
            application_id,
            job_id,
            name,
            email,
            phone,
            location,
            skills,
            years_experience,
            education,
            processing_status,
            score,
            breakdown,
            matched_skills,
            missing_skills,
            knocked_out,
            decision,
            job_version,
            scored_version,
            applied_at,
            scored_at
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final RowMapper<ApplicationViewResponse> rowMapper;

    public JdbcApplicationQueryRepository(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.rowMapper = this::mapRow;
    }

    @Override
    public boolean jobExists(long jobId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(1) FROM jobs WHERE job_id = ?",
                Integer.class,
                jobId
        );
        return count != null && count > 0;
    }

    @Override
    public Optional<ApplicationViewResponse> findByApplicationId(String applicationId) {
        if (applicationId == null || applicationId.isBlank()) {
            return Optional.empty();
        }
        String sql = "SELECT " + SELECT_COLUMNS + " FROM applications WHERE application_id = ?";
        List<ApplicationViewResponse> rows = jdbcTemplate.query(sql, rowMapper, applicationId);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(rows.get(0));
    }

    @Override
    public ApplicationSearchResponse searchByJob(ApplicationSearchCriteria criteria) {
        Objects.requireNonNull(criteria, "criteria must not be null");
        StringBuilder where = new StringBuilder(" WHERE job_id = ?");
        List<Object> params = new ArrayList<>();
        params.add(criteria.jobId());

        criteria.decision().ifPresent(decision -> {
            where.append(" AND decision = ?");
            params.add(decision.name());
        });

        criteria.processingStatus().ifPresent(status -> {
            where.append(" AND processing_status = ?");
            params.add(status.name());
        });

        if (criteria.minScore().compareTo(BigDecimal.ZERO) > 0) {
            where.append(" AND score >= ?");
            params.add(criteria.minScore());
        }

        for (String skill : criteria.requiredSkills()) {
            where.append(" AND ? = ANY(skills)");
            params.add(skill);
        }

        criteria.knockedOut().ifPresent(ko -> {
            where.append(" AND knocked_out = ?");
            params.add(ko);
        });

        criteria.queryText().ifPresent(q -> {
            String pattern = "%" + escapeLike(q.toLowerCase(Locale.ROOT)) + "%";
            where.append(" AND (LOWER(name) LIKE ? ESCAPE '\\' OR LOWER(email) LIKE ? ESCAPE '\\')");
            params.add(pattern);
            params.add(pattern);
        });

        String countSql = "SELECT COUNT(*) FROM applications" + where;
        Long totalCount = jdbcTemplate.queryForObject(countSql, Long.class, params.toArray());
        long total = totalCount == null ? 0L : totalCount;

        String orderBy = switch (criteria.sort()) {
            case SCORE -> " ORDER BY score DESC NULLS LAST, applied_at ASC, application_id ASC";
            case APPLIED_AT -> " ORDER BY applied_at ASC, application_id ASC";
            case NAME -> " ORDER BY LOWER(name) ASC, application_id ASC";
        };

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(criteria.limit());
        pageParams.add(criteria.offset());

        String dataSql = "SELECT " + SELECT_COLUMNS + " FROM applications" + where + orderBy + " LIMIT ? OFFSET ?";
        List<ApplicationViewResponse> applications = jdbcTemplate.query(dataSql, rowMapper, pageParams.toArray());

        return new ApplicationSearchResponse(
                criteria.jobId(),
                total,
                criteria.limit(),
                criteria.offset(),
                applications
        );
    }

    private ApplicationViewResponse mapRow(ResultSet rs, int rowNum) throws SQLException {
        CandidateDto candidate = new CandidateDto(
                rs.getString("name"),
                rs.getString("email"),
                rs.getString("phone"),
                rs.getString("location")
        );

        List<String> skills = readTextArray(rs.getArray("skills"), List.of());
        BigDecimal yearsExperience = rs.getBigDecimal("years_experience");
        EducationLevel education = EducationLevel.valueOf(rs.getString("education"));
        ProcessingStatus processingStatus = ProcessingStatus.valueOf(rs.getString("processing_status"));
        BigDecimal score = rs.getBigDecimal("score");
        ScoreBreakdownDto breakdown = parseBreakdown(rs.getString("breakdown"));
        List<String> matchedSkills = readTextArray(rs.getArray("matched_skills"), null);
        List<String> missingSkills = readTextArray(rs.getArray("missing_skills"), null);
        boolean knockedOut = rs.getBoolean("knocked_out");
        ApplicationDecision decision = ApplicationDecision.valueOf(rs.getString("decision"));
        int jobVersion = rs.getInt("job_version");
        Integer scoredVersion = rs.getObject("scored_version", Integer.class);
        Instant appliedAt = toInstant(rs.getTimestamp("applied_at"));
        Instant scoredAt = toInstant(rs.getTimestamp("scored_at"));

        return new ApplicationViewResponse(
                rs.getString("application_id"),
                rs.getLong("job_id"),
                candidate,
                skills,
                yearsExperience,
                education,
                processingStatus,
                score,
                null,
                breakdown,
                matchedSkills,
                missingSkills,
                knockedOut,
                decision,
                jobVersion,
                scoredVersion,
                appliedAt,
                scoredAt
        );
    }

    private ScoreBreakdownDto parseBreakdown(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, ScoreBreakdownDto.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize score breakdown JSON", e);
        }
    }

    private static List<String> readTextArray(Array sqlArray, List<String> defaultValue) throws SQLException {
        if (sqlArray == null) {
            return defaultValue;
        }
        Object raw = sqlArray.getArray();
        if (raw == null) {
            return defaultValue;
        }
        if (raw instanceof String[] strings) {
            return List.of(strings);
        }
        if (raw instanceof Object[] objects) {
            return Arrays.stream(objects).map(String::valueOf).toList();
        }
        return defaultValue;
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private static String escapeLike(String value) {
        return value
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }
}
