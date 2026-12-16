package com.smarthiring.ranking;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.redis.RedisKeySchema;
import com.smarthiring.system.SystemMetricsRegistry;
import com.smarthiring.system.SystemStatsResponse;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Array;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public class RedisPostgresJobAnalyticsRepository implements JobAnalyticsRepository {

    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final RedisKeySchema keySchema;
    private final SystemMetricsRegistry metricsRegistry;

    public RedisPostgresJobAnalyticsRepository(
            JdbcTemplate jdbcTemplate,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            SystemMetricsRegistry metricsRegistry
    ) {
        this(jdbcTemplate, redisTemplate, objectMapper, RedisKeySchema.DEFAULT, metricsRegistry);
    }

    public RedisPostgresJobAnalyticsRepository(
            JdbcTemplate jdbcTemplate,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            RedisKeySchema keySchema,
            SystemMetricsRegistry metricsRegistry
    ) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
        this.redisTemplate = redisTemplate;
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.keySchema = Objects.requireNonNull(keySchema, "keySchema must not be null");
        this.metricsRegistry = metricsRegistry;
    }

    @Override
    public Optional<JobStatsResponse> loadJobStats(long jobId) {
        List<String> reqRows = jdbcTemplate.query(
                "SELECT requirements::text FROM jobs WHERE job_id = ?",
                (rs, rowNum) -> rs.getString(1),
                jobId
        );
        if (reqRows.isEmpty()) {
            return Optional.empty();
        }
        SkillRequirements skillReqs = parseSkillRequirements(reqRows.get(0));

        FunnelRow dbFunnel = jdbcTemplate.queryForObject(
                """
                SELECT
                    COUNT(*) AS received,
                    COUNT(*) FILTER (WHERE processing_status = 'QUEUED') AS queued,
                    COUNT(*) FILTER (WHERE processing_status = 'SCORED') AS scored,
                    COUNT(*) FILTER (WHERE processing_status = 'FAILED') AS failed,
                    COUNT(*) FILTER (WHERE knocked_out = TRUE) AS knocked_out,
                    COUNT(*) FILTER (WHERE decision = 'SHORTLISTED') AS shortlisted,
                    COUNT(*) FILTER (WHERE decision = 'REJECTED') AS rejected,
                    COUNT(*) FILTER (WHERE decision = 'HIRED') AS hired
                FROM applications
                WHERE job_id = ?
                """,
                (rs, rowNum) -> new FunnelRow(
                        rs.getLong("received"),
                        rs.getLong("queued"),
                        rs.getLong("scored"),
                        rs.getLong("failed"),
                        rs.getLong("knocked_out"),
                        rs.getLong("shortlisted"),
                        rs.getLong("rejected"),
                        rs.getLong("hired")
                ),
                jobId
        );

        Map<String, Long> rawHistogram = readRedisCounts(keySchema.jobHistogram(jobId));
        Map<String, Long> rawSkills = readRedisCounts(keySchema.jobSkills(jobId));

        List<Double> scoredValues = jdbcTemplate.query(
                "SELECT score FROM applications WHERE job_id = ? AND processing_status = 'SCORED' AND score IS NOT NULL",
                (rs, rowNum) -> rs.getDouble(1),
                jobId
        );

        long redisHistSum = rawHistogram.values().stream().mapToLong(Long::longValue).sum();
        if (redisHistSum != dbFunnel.scored() && dbFunnel.scored() > 0L) {
            rawHistogram = new HashMap<>();
            for (double s : scoredValues) {
                rawHistogram.merge(JobAnalyticsCalculator.bucketForScore(s), 1L, Long::sum);
            }
        }

        if (rawSkills.isEmpty() && dbFunnel.scored() > 0L) {
            rawSkills = loadSkillsFromDatabase(jobId);
        }

        JobStatsResponse.FunnelStats funnel = new JobStatsResponse.FunnelStats(
                dbFunnel.received(),
                dbFunnel.queued(),
                dbFunnel.scored(),
                dbFunnel.failed(),
                dbFunnel.knockedOut(),
                dbFunnel.shortlisted(),
                dbFunnel.rejected(),
                dbFunnel.hired()
        );

        Map<String, Long> histogram = JobAnalyticsCalculator.canonicalHistogram(rawHistogram);
        JobStatsResponse.ScorePercentiles percentiles = JobAnalyticsCalculator.computePercentiles(scoredValues);
        List<JobStatsResponse.SkillCoverageItem> skillCoverage = JobAnalyticsCalculator.computeSkillCoverage(
                skillReqs.requiredSkills(),
                skillReqs.niceToHaveSkills(),
                rawSkills,
                dbFunnel.scored()
        );
        List<JobStatsResponse.MissingSkillItem> mostMissing = JobAnalyticsCalculator.computeMostMissingRequired(
                skillReqs.requiredSkills(),
                rawSkills,
                dbFunnel.scored()
        );

        double appsPerMin = 0.0;
        double scoredPerSec = 0.0;
        if (metricsRegistry != null) {
            SystemStatsResponse snap = metricsRegistry.snapshot(metricsRegistry.jobsCount());
            appsPerMin = JobAnalyticsCalculator.round(snap.applicationsPerSec() * 60.0, 2);
            scoredPerSec = JobAnalyticsCalculator.round(snap.scoredPerSec(), 2);
        }

        return Optional.of(new JobStatsResponse(
                jobId,
                funnel,
                histogram,
                percentiles,
                skillCoverage,
                mostMissing,
                appsPerMin,
                scoredPerSec
        ));
    }

    @Override
    public void reconcileJobAnalytics(long jobId) {
        if (redisTemplate == null) {
            return;
        }
        List<Double> scores = jdbcTemplate.query(
                "SELECT score FROM applications WHERE job_id = ? AND processing_status = 'SCORED' AND score IS NOT NULL",
                (rs, rowNum) -> rs.getDouble(1),
                jobId
        );
        Map<String, Long> histCounts = new HashMap<>();
        for (double s : scores) {
            histCounts.merge(JobAnalyticsCalculator.bucketForScore(s), 1L, Long::sum);
        }
        Map<String, Long> canonicalHist = JobAnalyticsCalculator.canonicalHistogram(histCounts);
        Map<String, String> histStrings = new LinkedHashMap<>();
        for (Map.Entry<String, Long> entry : canonicalHist.entrySet()) {
            histStrings.put(entry.getKey(), String.valueOf(entry.getValue()));
        }

        String histKey = keySchema.jobHistogram(jobId);
        redisTemplate.delete(histKey);
        redisTemplate.opsForHash().putAll(histKey, histStrings);

        Map<String, Long> dbSkills = loadSkillsFromDatabase(jobId);
        String skillsKey = keySchema.jobSkills(jobId);
        redisTemplate.delete(skillsKey);
        if (!dbSkills.isEmpty()) {
            Map<String, String> skillStrings = new HashMap<>();
            for (Map.Entry<String, Long> entry : dbSkills.entrySet()) {
                skillStrings.put(entry.getKey(), String.valueOf(entry.getValue()));
            }
            redisTemplate.opsForHash().putAll(skillsKey, skillStrings);
        }
    }

    private Map<String, Long> readRedisCounts(String key) {
        if (redisTemplate == null) {
            return Map.of();
        }
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(key);
        if (entries == null || entries.isEmpty()) {
            return Map.of();
        }
        Map<String, Long> result = new HashMap<>();
        for (Map.Entry<Object, Object> entry : entries.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                continue;
            }
            try {
                result.put(entry.getKey().toString(), Long.parseLong(entry.getValue().toString()));
            } catch (NumberFormatException ignored) {
            }
        }
        return result;
    }

    private Map<String, Long> loadSkillsFromDatabase(long jobId) {
        Map<String, Long> counts = new HashMap<>();
        jdbcTemplate.query(
                "SELECT skills FROM applications WHERE job_id = ? AND processing_status = 'SCORED'",
                rs -> {
                    Array sqlArr = rs.getArray("skills");
                    if (sqlArr != null) {
                        Object raw = sqlArr.getArray();
                        if (raw instanceof Object[] items) {
                            for (Object item : items) {
                                String normalized = SkillAliasNormalizer.normalize(String.valueOf(item));
                                if (!normalized.isEmpty()) {
                                    counts.merge(normalized, 1L, Long::sum);
                                }
                            }
                        }
                    }
                },
                jobId
        );
        return counts;
    }

    private SkillRequirements parseSkillRequirements(String json) {
        List<String> required = new ArrayList<>();
        List<String> niceToHave = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return new SkillRequirements(required, niceToHave);
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            JsonNode reqNode = root.path("required_skills");
            if (reqNode.isArray()) {
                for (JsonNode item : reqNode) {
                    String name = item.isTextual() ? item.asText() : item.path("name").asText("");
                    if (!name.isBlank()) {
                        required.add(name);
                    }
                }
            }
            JsonNode niceNode = root.path("nice_to_have_skills");
            if (niceNode.isArray()) {
                for (JsonNode item : niceNode) {
                    String name = item.asText("");
                    if (!name.isBlank()) {
                        niceToHave.add(name);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return new SkillRequirements(required, niceToHave);
    }

    private record SkillRequirements(List<String> requiredSkills, List<String> niceToHaveSkills) {
    }

    private record FunnelRow(
            long received,
            long queued,
            long scored,
            long failed,
            long knockedOut,
            long shortlisted,
            long rejected,
            long hired
    ) {
    }
}
