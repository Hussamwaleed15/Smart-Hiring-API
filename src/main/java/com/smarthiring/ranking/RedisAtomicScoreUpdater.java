package com.smarthiring.ranking;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.redis.RedisKeySchema;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public class RedisAtomicScoreUpdater implements AtomicScoreUpdater {

    public static final String SCRIPT_LOCATION = "redis/atomic_score_update.lua";
    public static final int DEFAULT_TOP_N = 10;
    public static final int MAX_CHANGES_CAP = 10_000;

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final RedisKeySchema keySchema;
    private final DefaultRedisScript<List> script;

    public RedisAtomicScoreUpdater(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this(redisTemplate, objectMapper, RedisKeySchema.DEFAULT);
    }

    public RedisAtomicScoreUpdater(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            RedisKeySchema keySchema
    ) {
        this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.keySchema = Objects.requireNonNull(keySchema, "keySchema must not be null");
        this.script = loadScript();
    }

    @Override
    public AtomicScoreUpdateResult applyScoredApplication(RankedApplicationRecord record, Instant scoredAt) {
        Objects.requireNonNull(record, "record must not be null");
        Instant effectiveScoredAt = scoredAt == null ? Instant.now() : scoredAt;

        List<String> keys = buildKeys(record.jobId(), record.applicationId());
        Object[] args = buildArgs(record, effectiveScoredAt);

        @SuppressWarnings("unchecked")
        List<Object> rawResult = redisTemplate.execute(script, keys, args);
        if (rawResult == null || rawResult.size() < 5) {
            throw new IllegalStateException("Atomic score update Lua script returned an invalid result");
        }

        AtomicScoreUpdateStatus status = AtomicScoreUpdateStatus.valueOf(String.valueOf(rawResult.get(0)));
        long changeSeq = parseLong(rawResult.get(1));
        boolean topChanged = parseLong(rawResult.get(2)) == 1L;
        String bucket = rawResult.get(3) == null ? "" : String.valueOf(rawResult.get(3));
        String prevBucket = rawResult.get(4) == null ? "" : String.valueOf(rawResult.get(4));

        return new AtomicScoreUpdateResult(status, changeSeq, topChanged, bucket, prevBucket);
    }

    @Override
    public String scriptSha1() {
        return script.getSha1();
    }

    public String scriptSource() {
        return script.getScriptAsString();
    }

    List<String> buildKeys(long jobId, String applicationId) {
        return List.of(
                keySchema.job(jobId),
                keySchema.jobRank(jobId),
                keySchema.prefix() + LeaderboardKeys.jobExactRankZSet(jobId),
                keySchema.prefix() + LeaderboardKeys.jobKnockedOutZSet(jobId),
                keySchema.prefix() + LeaderboardKeys.jobExactKnockedOutZSet(jobId),
                keySchema.application(applicationId),
                keySchema.jobHistogram(jobId),
                keySchema.jobSkills(jobId),
                keySchema.jobTop(jobId),
                keySchema.jobChanges(jobId),
                keySchema.jobsIds()
        );
    }

    Object[] buildArgs(RankedApplicationRecord record, Instant scoredAt) {
        String rankMember = LeaderboardKeyCodec.encode(record.score(), record.appliedAt(), record.applicationId());
        double compositeScore = RedisLeaderboardRepository.computeCompositeScore(record.score(), record.appliedAt());
        String histogramBucket = ScoreHistogramBucket.bucketFor(record.score());

        List<String> sortedSkills = new ArrayList<>(record.skills());
        Collections.sort(sortedSkills);
        String skillsCsv = String.join(",", sortedSkills);

        return new Object[] {
                String.valueOf(record.jobId()),
                record.applicationId(),
                record.candidateName(),
                record.score().toPlainString(),
                Double.toString(compositeScore),
                rankMember,
                record.appliedAt().toString(),
                record.decision().name(),
                String.valueOf(record.scoredVersion()),
                String.valueOf(record.knockedOut()),
                toJson(sortedSkills),
                record.breakdown() == null ? "" : toJson(record.breakdown()),
                toJson(record.matchedSkills()),
                toJson(record.missingSkills()),
                histogramBucket,
                skillsCsv,
                scoredAt.toString(),
                keySchema.jobPubChannel(record.jobId()),
                String.valueOf(DEFAULT_TOP_N),
                String.valueOf(MAX_CHANGES_CAP)
        };
    }

    private DefaultRedisScript<List> loadScript() {
        DefaultRedisScript<List> redisScript = new DefaultRedisScript<>();
        redisScript.setLocation(new ClassPathResource(SCRIPT_LOCATION));
        redisScript.setResultType(List.class);
        return redisScript;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize atomic score update payload", e);
        }
    }

    private static long parseLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(String.valueOf(value));
    }
}
