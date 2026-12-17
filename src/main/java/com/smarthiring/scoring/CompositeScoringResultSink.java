package com.smarthiring.scoring;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.applications.ResolvedApplicationProfile;
import com.smarthiring.persistence.ApplicationBatchWriter;
import com.smarthiring.persistence.ApplicationWriteRecord;
import com.smarthiring.ranking.AtomicScoreUpdater;
import com.smarthiring.ranking.Decision;
import com.smarthiring.ranking.LeaderboardRepository;
import com.smarthiring.ranking.RankedApplicationRecord;
import com.smarthiring.ranking.ScoreBreakdown;
import com.smarthiring.redis.RedisKeySchema;
import com.smarthiring.system.SystemMetricsRegistry;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.Objects;

public class CompositeScoringResultSink implements ScoringResultSink {
    private final StringRedisTemplate redisTemplate;
    private final RedisKeySchema keySchema;
    private final LeaderboardRepository leaderboardRepository;
    private final AtomicScoreUpdater atomicScoreUpdater;
    private final ApplicationBatchWriter batchWriter;
    private final SystemMetricsRegistry metricsRegistry;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public CompositeScoringResultSink(
            StringRedisTemplate redisTemplate,
            RedisKeySchema keySchema,
            LeaderboardRepository leaderboardRepository,
            ApplicationBatchWriter batchWriter,
            SystemMetricsRegistry metricsRegistry,
            Clock clock
    ) {
        this(redisTemplate, keySchema, leaderboardRepository, null, batchWriter, metricsRegistry, clock);
    }

    public CompositeScoringResultSink(
            StringRedisTemplate redisTemplate,
            RedisKeySchema keySchema,
            LeaderboardRepository leaderboardRepository,
            AtomicScoreUpdater atomicScoreUpdater,
            ApplicationBatchWriter batchWriter,
            SystemMetricsRegistry metricsRegistry,
            Clock clock
    ) {
        this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.keySchema = Objects.requireNonNull(keySchema, "keySchema must not be null");
        this.leaderboardRepository = Objects.requireNonNull(leaderboardRepository, "leaderboardRepository must not be null");
        this.atomicScoreUpdater = atomicScoreUpdater;
        this.batchWriter = Objects.requireNonNull(batchWriter, "batchWriter must not be null");
        this.metricsRegistry = Objects.requireNonNull(metricsRegistry, "metricsRegistry must not be null");
        this.objectMapper = new ObjectMapper();
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public boolean shouldSkipVersion(String applicationId, int jobVersion) {
        try {
            HashOperations<String, Object, Object> hashOps = redisTemplate.opsForHash();
            Object status = hashOps.get(keySchema.application(applicationId), "processing_status");
            if (status == null || !"SCORED".equalsIgnoreCase(status.toString())) {
                return false;
            }
            Object rawVersion = hashOps.get(keySchema.application(applicationId), "scored_version");
            if (rawVersion == null) {
                return false;
            }
            int existingVersion = Integer.parseInt(rawVersion.toString().trim());
            return existingVersion >= jobVersion;
        } catch (DataAccessException | NumberFormatException ignored) {
            return false;
        }
    }

    @Override
    public void accept(JobScoringProfile job, ResolvedApplicationProfile profile, ScoringOutcome outcome) {
        Instant now = clock.instant();
        ScoreBreakdown breakdown = new ScoreBreakdown(
                outcome.skillsScore(),
                outcome.experienceScore(),
                outcome.educationScore(),
                outcome.textSimilarityScore()
        );

        Decision decision = resolveExistingDecision(profile.applicationId());

        RankedApplicationRecord rankedRecord = new RankedApplicationRecord(
                profile.applicationId(),
                job.jobId(),
                profile.candidateName(),
                BigDecimal.valueOf(outcome.score()),
                profile.submittedAt(),
                decision,
                outcome.scoredVersion(),
                outcome.knockedOut(),
                new LinkedHashSet<>(profile.effectiveSkills()),
                breakdown,
                outcome.matchedSkills(),
                outcome.missingSkills()
        );

        if (atomicScoreUpdater != null) {
            com.smarthiring.ranking.AtomicScoreUpdateResult result =
                    atomicScoreUpdater.applyScoredApplication(rankedRecord, now);
            if (result != null && result.topChanged()) {
                persistTopChanged(job.jobId(), result.changeSeq(), now);
            }
        } else {
            leaderboardRepository.recordScoredApplication(rankedRecord);
        }

        ApplicationWriteRecord writeRecord = ApplicationWriteRecord.scored(
                profile.applicationId(),
                job.jobId(),
                profile.candidateName(),
                profile.normalizedEmail(),
                profile.phone(),
                profile.location(),
                profile.cvText(),
                profile.effectiveSkills(),
                profile.effectiveYearsExperience(),
                profile.effectiveEducation().name(),
                BigDecimal.valueOf(outcome.score()),
                encodeBreakdown(breakdown),
                outcome.matchedSkills(),
                outcome.missingSkills(),
                outcome.knockedOut(),
                job.version(),
                outcome.scoredVersion(),
                OffsetDateTime.ofInstant(profile.submittedAt(), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(now, ZoneOffset.UTC)
        );
        batchWriter.enqueueApplication(writeRecord);
        batchWriter.flushApplications();
        metricsRegistry.recordApplicationScored();
    }

    private Decision resolveExistingDecision(String applicationId) {
        try {
            Object raw = redisTemplate.opsForHash().get(keySchema.application(applicationId), "decision");
            if (raw != null && !raw.toString().isBlank()) {
                return Decision.valueOf(raw.toString().trim());
            }
        } catch (RuntimeException ignored) {
        }
        return Decision.NEW;
    }

    private String encodeBreakdown(ScoreBreakdown breakdown) {
        try {
            return objectMapper.writeValueAsString(breakdown);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Failed to serialize score breakdown", exception);
        }
    }

    /**
     * Durable copy of TOP_CHANGED in job_changes (the contract's low-volume event set), which also advances
     * jobs.change_seq so a feed rebuilt from PostgreSQL never re-uses a sequence number. Best effort: a failure here
     * must not fail scoring (the Redis feed already has the event).
     */
    private void persistTopChanged(long jobId, long seq, Instant now) {
        try {
            String top = redisTemplate.opsForValue().get(keySchema.jobTop(jobId));
            batchWriter.enqueueChange(new com.smarthiring.persistence.JobChangeRecord(jobId, seq, "TOP_CHANGED",
                    "{\"top\":" + (top == null || top.isBlank() ? "[]" : top) + "}",
                    OffsetDateTime.ofInstant(now, ZoneOffset.UTC)));
            batchWriter.flushChanges();
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(CompositeScoringResultSink.class)
                    .warn("could not persist TOP_CHANGED #{} for job {}", seq, jobId, e);
        }
    }
}
