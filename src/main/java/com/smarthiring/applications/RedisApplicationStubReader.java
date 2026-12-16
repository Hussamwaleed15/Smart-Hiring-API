package com.smarthiring.applications;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.redis.RedisKeySchema;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public class RedisApplicationStubReader {

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final RedisKeySchema keySchema;

    public RedisApplicationStubReader(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this(redisTemplate, objectMapper, RedisKeySchema.DEFAULT);
    }

    public RedisApplicationStubReader(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            RedisKeySchema keySchema
    ) {
        this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.keySchema = Objects.requireNonNull(keySchema, "keySchema must not be null");
    }

    public Optional<ApplicationViewResponse> findStub(String applicationId) {
        if (applicationId == null || applicationId.isBlank()) {
            return Optional.empty();
        }
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(keySchema.application(applicationId));
        if (entries == null || entries.isEmpty()) {
            return Optional.empty();
        }
        Object jobIdObj = entries.get("job_id");
        if (jobIdObj == null) {
            return Optional.empty();
        }
        long jobId = Long.parseLong(jobIdObj.toString());
        String name = stringOrNull(entries.get("name"));
        if (name == null) {
            name = stringOrNull(entries.get("candidate_name"));
        }
        CandidateDto candidate = new CandidateDto(
                name,
                stringOrNull(entries.get("email")),
                stringOrNull(entries.get("phone")),
                stringOrNull(entries.get("location"))
        );

        List<String> skills = parseStringList(stringOrNull(entries.get("skills")), List.of());
        BigDecimal yearsExperience = parseDecimal(stringOrNull(entries.get("years_experience")), BigDecimal.ZERO);
        EducationLevel education = parseEnum(EducationLevel.class, stringOrNull(entries.get("education")), EducationLevel.NONE);
        ProcessingStatus status = parseEnum(ProcessingStatus.class, stringOrNull(entries.get("processing_status")), ProcessingStatus.QUEUED);
        BigDecimal score = parseDecimal(stringOrNull(entries.get("score")), null);
        ScoreBreakdownDto breakdown = parseBreakdown(stringOrNull(entries.get("breakdown")));
        List<String> matchedSkills = parseStringList(stringOrNull(entries.get("matched_skills")), null);
        List<String> missingSkills = parseStringList(stringOrNull(entries.get("missing_skills")), null);
        boolean knockedOut = Boolean.parseBoolean(stringOrNull(entries.get("knocked_out")));
        ApplicationDecision decision = parseEnum(ApplicationDecision.class, stringOrNull(entries.get("decision")), ApplicationDecision.NEW);
        int jobVersion = parseInt(stringOrNull(entries.get("job_version")), 1);
        Integer scoredVersion = parseNullableInt(stringOrNull(entries.get("scored_version")));
        Instant appliedAt = parseInstant(stringOrNull(entries.get("applied_at")));
        Instant scoredAt = parseInstant(stringOrNull(entries.get("scored_at")));

        return Optional.of(new ApplicationViewResponse(
                applicationId,
                jobId,
                candidate,
                skills,
                yearsExperience,
                education,
                status,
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
        ));
    }

    private List<String> parseStringList(String json, List<String> fallback) {
        if (json == null || json.isBlank()) {
            return fallback;
        }
        try {
            return objectMapper.readValue(json, STRING_LIST_TYPE);
        } catch (JsonProcessingException e) {
            return fallback;
        }
    }

    private ScoreBreakdownDto parseBreakdown(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, ScoreBreakdownDto.class);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private static String stringOrNull(Object value) {
        return value == null ? null : value.toString();
    }

    private static BigDecimal parseDecimal(String raw, BigDecimal fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return new BigDecimal(raw);
    }

    private static int parseInt(String raw, int fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return Integer.parseInt(raw);
    }

    private static Integer parseNullableInt(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return Integer.valueOf(raw);
    }

    private static Instant parseInstant(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return Instant.parse(raw);
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> enumType, String raw, E fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return Enum.valueOf(enumType, raw);
    }
}
