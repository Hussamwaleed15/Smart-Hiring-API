package com.smarthiring.ranking;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.Limit;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.StringRedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

/**
 * Redis implementation of {@link LeaderboardRepository} following {@code docs/API_CONTRACT.md}.
 *
 * <p>Maintains the contract's {@code job:{id}:rank} ZSET (member = {@code application_id})
 * together with a lossless zero-score lexicographical ZSET {@code job:{id}:rank:exact}
 * (member = {@link LeaderboardKeyCodec}) so hot-path queries, live rank lookups, and
 * filtered scans execute in {@code O(log N + K)} without IEEE 754 floating-point tie loss.
 */
public class RedisLeaderboardRepository implements LeaderboardRepository {

    public static final long MAX_TIME_SECONDS = 2_500_000_000L;
    private static final double TIME_FACTOR = 10_000_000_000.0;
    private static final int PIPELINE_BATCH_SIZE = 1_000;
    private static final int SCAN_BATCH_SIZE = 500;

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public RedisLeaderboardRepository(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    /**
     * Coarse composite double stored in {@code job:{id}:rank} alongside the exact lex index.
     * Retained for contract ZSET compatibility; exact ordering comes from {@link LeaderboardKeyCodec}.
     */
    public static double computeCompositeScore(BigDecimal score, Instant appliedAt) {
        Objects.requireNonNull(score, "score must not be null");
        Objects.requireNonNull(appliedAt, "appliedAt must not be null");
        BigDecimal normalized = score.setScale(2, RoundingMode.HALF_UP);
        if (normalized.compareTo(BigDecimal.ZERO) < 0 || normalized.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("score must be between 0.00 and 100.00");
        }
        long basisPoints = normalized.movePointRight(2).longValueExact();
        long epochSeconds = appliedAt.getEpochSecond();
        long timeOffset = Math.max(0, MAX_TIME_SECONDS - epochSeconds);
        return (basisPoints * TIME_FACTOR) + timeOffset;
    }

    @Override
    public boolean jobExists(long jobId) {
        Boolean member = redisTemplate.opsForSet().isMember(LeaderboardKeys.JOBS_IDS_SET, String.valueOf(jobId));
        if (Boolean.TRUE.equals(member)) {
            return true;
        }
        return Boolean.TRUE.equals(redisTemplate.hasKey(LeaderboardKeys.jobHash(jobId)));
    }

    @Override
    public void saveJobMetadata(JobProjectionMetadata metadata) {
        Objects.requireNonNull(metadata, "metadata must not be null");
        String jobKey = LeaderboardKeys.jobHash(metadata.jobId());

        Map<String, String> hash = new HashMap<>();
        hash.put("job_id", String.valueOf(metadata.jobId()));
        hash.put("version", String.valueOf(metadata.version()));
        hash.put("change_seq", String.valueOf(metadata.changeSeq()));
        hash.put("blind_review", String.valueOf(metadata.blindReview()));
        hash.put("received", String.valueOf(metadata.totalReceived()));
        hash.put("scored", String.valueOf(metadata.totalScored()));
        hash.put("knocked_out", String.valueOf(metadata.totalKnockedOut()));

        redisTemplate.opsForHash().putAll(jobKey, hash);
        redisTemplate.opsForSet().add(LeaderboardKeys.JOBS_IDS_SET, String.valueOf(metadata.jobId()));
    }

    @Override
    public void recordScoredApplication(RankedApplicationRecord record) {
        Objects.requireNonNull(record, "record must not be null");
        long jobId = record.jobId();
        String appId = record.applicationId();
        String appKey = LeaderboardKeys.applicationHash(appId);

        Object previousRankMemberObj = redisTemplate.opsForHash().get(appKey, "rank_member");
        String previousRankMember = previousRankMemberObj == null ? null : previousRankMemberObj.toString();

        String newRankMember = LeaderboardKeyCodec.encode(record.score(), record.appliedAt(), appId);
        double compositeScore = computeCompositeScore(record.score(), record.appliedAt());
        Map<String, String> appData = serializeApplication(record, newRankMember);

        String rankKey = LeaderboardKeys.jobRankZSet(jobId);
        String exactRankKey = LeaderboardKeys.jobExactRankZSet(jobId);
        String koKey = LeaderboardKeys.jobKnockedOutZSet(jobId);
        String exactKoKey = LeaderboardKeys.jobExactKnockedOutZSet(jobId);

        redisTemplate.executePipelined((RedisCallback<Object>) connection -> {
            StringRedisConnection conn = (StringRedisConnection) connection;
            conn.hMSet(appKey, appData);

            if (previousRankMember != null && !previousRankMember.equals(newRankMember)) {
                conn.zRem(exactRankKey, previousRankMember);
                conn.zRem(exactKoKey, previousRankMember);
            }

            if (record.knockedOut()) {
                conn.zRem(rankKey, appId);
                conn.zRem(exactRankKey, newRankMember);
                conn.zAdd(koKey, compositeScore, appId);
                conn.zAdd(exactKoKey, 0.0, newRankMember);
            } else {
                conn.zRem(koKey, appId);
                conn.zRem(exactKoKey, newRankMember);
                conn.zAdd(rankKey, compositeScore, appId);
                conn.zAdd(exactRankKey, 0.0, newRankMember);
            }

            conn.sAdd(LeaderboardKeys.JOBS_IDS_SET, String.valueOf(jobId));
            return null;
        });
    }

    @Override
    public Optional<Integer> getLiveRank(long jobId, String applicationId) {
        if (applicationId == null || applicationId.isBlank() || !jobExists(jobId)) {
            return Optional.empty();
        }
        String appKey = LeaderboardKeys.applicationHash(applicationId);
        List<Object> fields = redisTemplate.opsForHash().multiGet(appKey, List.of("job_id", "knocked_out", "rank_member"));
        if (fields == null || fields.size() < 3 || fields.get(0) == null || fields.get(2) == null) {
            return Optional.empty();
        }
        if (Long.parseLong(fields.get(0).toString()) != jobId) {
            return Optional.empty();
        }
        if (Boolean.parseBoolean(String.valueOf(fields.get(1)))) {
            return Optional.empty();
        }
        String rankMember = fields.get(2).toString();
        Long rank0 = redisTemplate.opsForZSet().rank(LeaderboardKeys.jobExactRankZSet(jobId), rankMember);
        return rank0 == null ? Optional.empty() : Optional.of(Math.toIntExact(rank0 + 1));
    }

    @Override
    public LeaderboardResponse queryLeaderboard(LeaderboardQuery query) {
        Objects.requireNonNull(query, "query must not be null");
        long jobId = query.jobId();
        String jobKey = LeaderboardKeys.jobHash(jobId);

        List<Object> rawJobMeta = redisTemplate.opsForHash().multiGet(
                jobKey,
                List.of("version", "change_seq", "blind_review", "received", "scored")
        );

        if ((rawJobMeta == null || rawJobMeta.stream().allMatch(Objects::isNull)) && !jobExists(jobId)) {
            throw new JobNotFoundException(jobId);
        }

        int version = parseOrDefault(rawJobMeta, 0, 1);
        long changeSeq = parseOrDefault(rawJobMeta, 1, 0L);
        boolean blindReview = parseOrDefault(rawJobMeta, 2, false);
        long totalReceived = parseOrDefault(rawJobMeta, 3, 0L);
        long totalScored = parseOrDefault(rawJobMeta, 4, 0L);

        String exactRankKey = LeaderboardKeys.jobExactRankZSet(jobId);
        Long totalRankedCount = redisTemplate.opsForZSet().zCard(exactRankKey);
        long totalRanked = totalRankedCount == null ? 0L : totalRankedCount;

        List<LeaderboardEntry> entries;
        if (query.isHotPathUnfiltered()) {
            entries = queryHotPathEntries(exactRankKey, query.offset(), query.limit(), blindReview, query.includeBreakdown());
        } else if (isMinScoreOnlyFilter(query)) {
            entries = queryMinScoreHotPath(exactRankKey, query, blindReview);
        } else {
            entries = queryFilteredEntries(jobId, exactRankKey, query, blindReview);
        }

        return new LeaderboardResponse(
                jobId,
                version,
                changeSeq,
                Instant.now(),
                totalReceived,
                totalScored,
                totalRanked,
                query.limit(),
                query.offset(),
                entries
        );
    }

    private boolean isMinScoreOnlyFilter(LeaderboardQuery query) {
        return query.decision().isEmpty()
                && query.requiredSkills().isEmpty()
                && !query.includeKnockedOut();
    }

    private List<LeaderboardEntry> queryHotPathEntries(
            String exactRankKey,
            int offset,
            int limit,
            boolean blindReview,
            boolean includeBreakdown
    ) {
        long stop = (long) offset + limit - 1;
        Set<String> members = redisTemplate.opsForZSet().range(exactRankKey, offset, stop);
        if (members == null || members.isEmpty()) {
            return List.of();
        }
        return hydrateEntries(members, offset + 1, blindReview, includeBreakdown);
    }

    private List<LeaderboardEntry> queryMinScoreHotPath(
            String exactRankKey,
            LeaderboardQuery query,
            boolean blindReview
    ) {
        String upperBound = LeaderboardKeyCodec.exclusiveUpperBoundForMinScore(query.minScore());
        Range<String> range = Range.leftUnbounded(Range.Bound.exclusive(upperBound));
        Limit limit = Limit.limit().offset(query.offset()).count(query.limit());
        Set<String> members = redisTemplate.opsForZSet().rangeByLex(exactRankKey, range, limit);
        if (members == null || members.isEmpty()) {
            return List.of();
        }
        return hydrateEntries(members, query.offset() + 1, blindReview, query.includeBreakdown());
    }

    private List<LeaderboardEntry> hydrateEntries(
            Collection<String> members,
            int startRank,
            boolean blindReview,
            boolean includeBreakdown
    ) {
        List<String> appIds = new ArrayList<>(members.size());
        for (String member : members) {
            appIds.add(LeaderboardKeyCodec.extractApplicationId(member));
        }

        List<RankedApplicationRecord> records = fetchRecordsPipelined(appIds);
        List<LeaderboardEntry> entries = new ArrayList<>(records.size());
        int currentRank = startRank;
        for (RankedApplicationRecord record : records) {
            if (record != null) {
                entries.add(toEntry(record, currentRank, blindReview, includeBreakdown));
            }
            currentRank++;
        }
        return Collections.unmodifiableList(entries);
    }

    private List<LeaderboardEntry> queryFilteredEntries(
            long jobId,
            String exactRankKey,
            LeaderboardQuery query,
            boolean blindReview
    ) {
        List<LeaderboardEntry> entries = new ArrayList<>(query.limit());
        int matchedRankedCount = 0;
        int targetMatchedRanked = query.offset() + query.limit();
        boolean hasMinScore = query.minScore().compareTo(BigDecimal.ZERO) > 0;
        String upperBound = hasMinScore ? LeaderboardKeyCodec.exclusiveUpperBoundForMinScore(query.minScore()) : null;

        long cursor = 0;
        boolean exhaustedRanked = false;
        while (!exhaustedRanked && matchedRankedCount < targetMatchedRanked) {
            Set<String> batchMembers = redisTemplate.opsForZSet().range(exactRankKey, cursor, cursor + SCAN_BATCH_SIZE - 1);
            if (batchMembers == null || batchMembers.isEmpty()) {
                exhaustedRanked = true;
                break;
            }

            List<String> eligibleAppIds = new ArrayList<>(batchMembers.size());
            List<Integer> globalRanks = new ArrayList<>(batchMembers.size());
            int indexInBatch = 0;
            for (String member : batchMembers) {
                if (upperBound != null && member.compareTo(upperBound) >= 0) {
                    exhaustedRanked = true;
                    break;
                }
                eligibleAppIds.add(LeaderboardKeyCodec.extractApplicationId(member));
                globalRanks.add(Math.toIntExact(cursor + indexInBatch + 1));
                indexInBatch++;
            }

            if (!eligibleAppIds.isEmpty()) {
                List<RankedApplicationRecord> records = fetchRecordsPipelined(eligibleAppIds);
                for (int i = 0; i < records.size(); i++) {
                    RankedApplicationRecord rec = records.get(i);
                    if (rec != null && matchesFilters(rec, query)) {
                        if (matchedRankedCount >= query.offset() && entries.size() < query.limit()) {
                            entries.add(toEntry(rec, globalRanks.get(i), blindReview, query.includeBreakdown()));
                        }
                        matchedRankedCount++;
                        if (matchedRankedCount >= targetMatchedRanked) {
                            break;
                        }
                    }
                }
            }

            if (batchMembers.size() < SCAN_BATCH_SIZE) {
                exhaustedRanked = true;
            }
            cursor += batchMembers.size();
        }

        if (query.includeKnockedOut() && entries.size() < query.limit()) {
            String exactKoKey = LeaderboardKeys.jobExactKnockedOutZSet(jobId);
            int koOffset = Math.max(0, query.offset() - matchedRankedCount);
            int koMatched = 0;
            long koCursor = 0;
            boolean exhaustedKo = false;

            while (!exhaustedKo && entries.size() < query.limit()) {
                Set<String> batchMembers = redisTemplate.opsForZSet().range(exactKoKey, koCursor, koCursor + SCAN_BATCH_SIZE - 1);
                if (batchMembers == null || batchMembers.isEmpty()) {
                    break;
                }

                List<String> koAppIds = new ArrayList<>(batchMembers.size());
                for (String member : batchMembers) {
                    if (upperBound != null && member.compareTo(upperBound) >= 0) {
                        exhaustedKo = true;
                        break;
                    }
                    koAppIds.add(LeaderboardKeyCodec.extractApplicationId(member));
                }

                if (!koAppIds.isEmpty()) {
                    List<RankedApplicationRecord> records = fetchRecordsPipelined(koAppIds);
                    for (RankedApplicationRecord rec : records) {
                        if (rec != null && matchesFilters(rec, query)) {
                            if (koMatched >= koOffset && entries.size() < query.limit()) {
                                entries.add(toEntry(rec, null, blindReview, query.includeBreakdown()));
                            }
                            koMatched++;
                            if (entries.size() >= query.limit()) {
                                break;
                            }
                        }
                    }
                }

                if (batchMembers.size() < SCAN_BATCH_SIZE) {
                    break;
                }
                koCursor += batchMembers.size();
            }
        }

        return Collections.unmodifiableList(entries);
    }

    private List<RankedApplicationRecord> fetchRecordsPipelined(List<String> appIds) {
        if (appIds.isEmpty()) {
            return List.of();
        }
        List<Object> pipelineResults = redisTemplate.executePipelined((RedisCallback<Object>) connection -> {
            StringRedisConnection conn = (StringRedisConnection) connection;
            for (String appId : appIds) {
                conn.hGetAll(LeaderboardKeys.applicationHash(appId));
            }
            return null;
        });

        List<RankedApplicationRecord> records = new ArrayList<>(appIds.size());
        for (Object item : pipelineResults) {
            if (item instanceof Map<?, ?> rawMap && !rawMap.isEmpty()) {
                records.add(deserializeApplication(rawMap));
            } else {
                records.add(null);
            }
        }
        return records;
    }

    private boolean matchesFilters(RankedApplicationRecord record, LeaderboardQuery query) {
        if (record.score().compareTo(query.minScore()) < 0) {
            return false;
        }
        if (query.decision().isPresent() && record.decision() != query.decision().get()) {
            return false;
        }
        if (!query.requiredSkills().isEmpty()) {
            Set<String> candSkills = record.skills();
            if (!candSkills.containsAll(query.requiredSkills())) {
                return false;
            }
        }
        return true;
    }

    private LeaderboardEntry toEntry(RankedApplicationRecord record, Integer rank, boolean blindReview, boolean includeBreakdown) {
        String displayName = blindReview
                ? "Candidate " + record.applicationId()
                : record.candidateName();

        ScoreBreakdown breakdown = includeBreakdown ? record.breakdown() : null;
        List<String> matched = includeBreakdown ? record.matchedSkills() : null;
        List<String> missing = includeBreakdown ? record.missingSkills() : null;

        return new LeaderboardEntry(
                rank,
                record.applicationId(),
                displayName,
                record.score().doubleValue(),
                record.decision(),
                record.scoredVersion(),
                breakdown,
                matched,
                missing
        );
    }

    @Override
    public void rebuildLeaderboard(JobProjectionMetadata metadata, List<RankedApplicationRecord> records) {
        Objects.requireNonNull(metadata, "metadata must not be null");
        Objects.requireNonNull(records, "records must not be null");
        long jobId = metadata.jobId();

        String rankKey = LeaderboardKeys.jobRankZSet(jobId);
        String exactRankKey = LeaderboardKeys.jobExactRankZSet(jobId);
        String koKey = LeaderboardKeys.jobKnockedOutZSet(jobId);
        String exactKoKey = LeaderboardKeys.jobExactKnockedOutZSet(jobId);

        String tmpSuffix = ":rebuild:" + UUID.randomUUID();
        String tmpRankKey = rankKey + tmpSuffix;
        String tmpExactRankKey = exactRankKey + tmpSuffix;
        String tmpKoKey = koKey + tmpSuffix;
        String tmpExactKoKey = exactKoKey + tmpSuffix;

        boolean hasRanked = false;
        boolean hasKnockedOut = false;

        Set<String> oldIds = new HashSet<>();
        Set<String> existingRanked = redisTemplate.opsForZSet().range(rankKey, 0, -1);
        if (existingRanked != null) {
            oldIds.addAll(existingRanked);
        }
        Set<String> existingKo = redisTemplate.opsForZSet().range(koKey, 0, -1);
        if (existingKo != null) {
            oldIds.addAll(existingKo);
        }

        for (RankedApplicationRecord rec : records) {
            oldIds.remove(rec.applicationId());
            if (rec.knockedOut()) {
                hasKnockedOut = true;
            } else {
                hasRanked = true;
            }
        }

        for (int start = 0; start < records.size(); start += PIPELINE_BATCH_SIZE) {
            int end = Math.min(start + PIPELINE_BATCH_SIZE, records.size());
            List<RankedApplicationRecord> chunk = records.subList(start, end);
            redisTemplate.executePipelined((RedisCallback<Object>) connection -> {
                StringRedisConnection conn = (StringRedisConnection) connection;
                for (RankedApplicationRecord rec : chunk) {
                    String rankMember = LeaderboardKeyCodec.encode(rec.score(), rec.appliedAt(), rec.applicationId());
                    String appKey = LeaderboardKeys.applicationHash(rec.applicationId());
                    conn.hMSet(appKey, serializeApplication(rec, rankMember));

                    double compositeScore = computeCompositeScore(rec.score(), rec.appliedAt());
                    if (rec.knockedOut()) {
                        conn.zAdd(tmpKoKey, compositeScore, rec.applicationId());
                        conn.zAdd(tmpExactKoKey, 0.0, rankMember);
                    } else {
                        conn.zAdd(tmpRankKey, compositeScore, rec.applicationId());
                        conn.zAdd(tmpExactRankKey, 0.0, rankMember);
                    }
                }
                return null;
            });
        }

        final boolean finalHasRanked = hasRanked;
        final boolean finalHasKnockedOut = hasKnockedOut;
        redisTemplate.execute((RedisCallback<Object>) connection -> {
            byte[] rankBytes = rankKey.getBytes(StandardCharsets.UTF_8);
            byte[] exactRankBytes = exactRankKey.getBytes(StandardCharsets.UTF_8);
            byte[] koBytes = koKey.getBytes(StandardCharsets.UTF_8);
            byte[] exactKoBytes = exactKoKey.getBytes(StandardCharsets.UTF_8);

            if (finalHasRanked) {
                connection.keyCommands().rename(tmpRankKey.getBytes(StandardCharsets.UTF_8), rankBytes);
                connection.keyCommands().rename(tmpExactRankKey.getBytes(StandardCharsets.UTF_8), exactRankBytes);
            } else {
                connection.keyCommands().del(rankBytes, exactRankBytes);
            }

            if (finalHasKnockedOut) {
                connection.keyCommands().rename(tmpKoKey.getBytes(StandardCharsets.UTF_8), koBytes);
                connection.keyCommands().rename(tmpExactKoKey.getBytes(StandardCharsets.UTF_8), exactKoBytes);
            } else {
                connection.keyCommands().del(koBytes, exactKoBytes);
            }
            return null;
        });

        deleteAppHashesInBatches(oldIds);
        saveJobMetadata(metadata);
    }

    @Override
    public void deleteJobLeaderboard(long jobId) {
        String jobKey = LeaderboardKeys.jobHash(jobId);
        String rankKey = LeaderboardKeys.jobRankZSet(jobId);
        String exactRankKey = LeaderboardKeys.jobExactRankZSet(jobId);
        String koKey = LeaderboardKeys.jobKnockedOutZSet(jobId);
        String exactKoKey = LeaderboardKeys.jobExactKnockedOutZSet(jobId);

        Set<String> allAppIds = new HashSet<>();
        Set<String> rankedAppIds = redisTemplate.opsForZSet().range(rankKey, 0, -1);
        if (rankedAppIds != null) {
            allAppIds.addAll(rankedAppIds);
        }
        Set<String> koAppIds = redisTemplate.opsForZSet().range(koKey, 0, -1);
        if (koAppIds != null) {
            allAppIds.addAll(koAppIds);
        }

        deleteAppHashesInBatches(allAppIds);
        redisTemplate.delete(List.of(jobKey, rankKey, exactRankKey, koKey, exactKoKey));
        redisTemplate.opsForSet().remove(LeaderboardKeys.JOBS_IDS_SET, String.valueOf(jobId));
    }

    private void deleteAppHashesInBatches(Set<String> appIds) {
        if (appIds.isEmpty()) {
            return;
        }
        List<String> batch = new ArrayList<>(PIPELINE_BATCH_SIZE);
        for (String id : appIds) {
            batch.add(LeaderboardKeys.applicationHash(id));
            if (batch.size() == PIPELINE_BATCH_SIZE) {
                redisTemplate.delete(batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            redisTemplate.delete(batch);
        }
    }

    private Map<String, String> serializeApplication(RankedApplicationRecord rec, String rankMember) {
        Map<String, String> map = new HashMap<>();
        map.put("application_id", rec.applicationId());
        map.put("job_id", String.valueOf(rec.jobId()));
        map.put("name", rec.candidateName());
        map.put("score", rec.score().toPlainString());
        map.put("applied_at", rec.appliedAt().toString());
        map.put("decision", rec.decision().name());
        map.put("scored_version", String.valueOf(rec.scoredVersion()));
        map.put("knocked_out", String.valueOf(rec.knockedOut()));
        map.put("rank_member", rankMember);

        try {
            map.put("skills", objectMapper.writeValueAsString(rec.skills()));
            if (rec.breakdown() != null) {
                map.put("breakdown", objectMapper.writeValueAsString(rec.breakdown()));
            }
            if (rec.matchedSkills() != null) {
                map.put("matched", objectMapper.writeValueAsString(rec.matchedSkills()));
            }
            if (rec.missingSkills() != null) {
                map.put("missing", objectMapper.writeValueAsString(rec.missingSkills()));
            }
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize application details", e);
        }
        return map;
    }

    private RankedApplicationRecord deserializeApplication(Map<?, ?> raw) {
        String appId = String.valueOf(raw.get("application_id"));
        long jobId = Long.parseLong(String.valueOf(raw.get("job_id")));
        String name = String.valueOf(raw.get("name"));
        BigDecimal score = new BigDecimal(String.valueOf(raw.get("score")));
        Instant appliedAt = Instant.parse(String.valueOf(raw.get("applied_at")));
        Decision decision = Decision.fromStoredValue(String.valueOf(raw.get("decision")));
        Object verObj = raw.get("scored_version");
        int scoredVersion = verObj == null ? 1 : Integer.parseInt(verObj.toString());
        Object koObj = raw.get("knocked_out");
        boolean knockedOut = koObj != null && Boolean.parseBoolean(koObj.toString());

        Set<String> skills = Set.of();
        Object skillsJson = raw.get("skills");
        if (skillsJson != null) {
            try {
                skills = objectMapper.readValue(skillsJson.toString(), new TypeReference<>() {});
            } catch (Exception ignored) {
            }
        }

        ScoreBreakdown breakdown = null;
        Object breakdownJson = raw.get("breakdown");
        if (breakdownJson != null) {
            try {
                breakdown = objectMapper.readValue(breakdownJson.toString(), ScoreBreakdown.class);
            } catch (Exception ignored) {
            }
        }

        List<String> matched = List.of();
        Object matchedJson = raw.get("matched");
        if (matchedJson != null) {
            try {
                matched = objectMapper.readValue(matchedJson.toString(), new TypeReference<>() {});
            } catch (Exception ignored) {
            }
        }

        List<String> missing = List.of();
        Object missingJson = raw.get("missing");
        if (missingJson != null) {
            try {
                missing = objectMapper.readValue(missingJson.toString(), new TypeReference<>() {});
            } catch (Exception ignored) {
            }
        }

        return new RankedApplicationRecord(
                appId, jobId, name, score, appliedAt, decision, scoredVersion, knockedOut,
                skills, breakdown, matched, missing
        );
    }

    @SuppressWarnings("unchecked")
    private <T> T parseOrDefault(List<Object> list, int index, T defaultValue) {
        if (list == null || index >= list.size()) {
            return defaultValue;
        }
        Object item = list.get(index);
        if (item == null) {
            return defaultValue;
        }
        String s = item.toString();
        if (defaultValue instanceof Integer) {
            return (T) Integer.valueOf(s);
        }
        if (defaultValue instanceof Long) {
            return (T) Long.valueOf(s);
        }
        if (defaultValue instanceof Boolean) {
            return (T) Boolean.valueOf(s);
        }
        return (T) s;
    }
}
