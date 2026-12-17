package com.smarthiring.ranking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedisAtomicScoreUpdaterTest {

    private InMemoryAtomicRedisTemplate fakeRedis;
    private RedisAtomicScoreUpdater updater;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        fakeRedis = new InMemoryAtomicRedisTemplate();
        fakeRedis.initJob(2001L, 1, 3, false);
        updater = new RedisAtomicScoreUpdater(fakeRedis, objectMapper);
    }

    @Test
    void loadsLuaScriptWithValidSha1AndRequiredAtomicPrimitives() {
        String sha1 = updater.scriptSha1();
        String source = updater.scriptSource();

        assertNotNull(sha1);
        assertEquals(40, sha1.length());
        assertTrue(source.contains("IGNORED_DUPLICATE"));
        assertTrue(source.contains("IGNORED_STALE_VERSION"));
        assertTrue(source.contains("TOP_CHANGED"));
        assertTrue(source.contains("HINCRBY"));
        assertTrue(source.contains("ZADD"));
        assertTrue(source.contains("LTRIM"));
        assertTrue(source.contains("PUBLISH"));
    }

    @Test
    void appliesNewScoreAtomicallyAndEmitsTopChangedEvent() {
        RankedApplicationRecord record = sampleRecord("app-1", 2001L, "Nour Adel", "92.50", 1, false, Set.of("python", "kafka"));
        Instant scoredAt = Instant.parse("2026-12-16T10:00:00Z");

        AtomicScoreUpdateResult result = updater.applyScoredApplication(record, scoredAt);

        assertEquals(AtomicScoreUpdateStatus.APPLIED_NEW, result.status());
        assertTrue(result.wasApplied());
        assertTrue(result.topChanged());
        assertEquals(2L, result.changeSeq()); // APPLICATION_SCORED (1) then TOP_CHANGED (2)
        assertEquals("90-100", result.histogramBucket());
        assertEquals("", result.previousHistogramBucket());

        assertEquals(1L, fakeRedis.getJobCounter(2001L, "scored"));
        assertEquals(0L, fakeRedis.getJobCounter(2001L, "knocked_out"));
        assertEquals(1L, fakeRedis.getHistogramCount(2001L, "90-100"));
        assertEquals(1L, fakeRedis.getSkillCount(2001L, "python"));
        assertEquals(1L, fakeRedis.getSkillCount(2001L, "kafka"));
        assertEquals(2, fakeRedis.getChanges(2001L).size());
        assertEquals(2, fakeRedis.getPublishedEvents(2001L).size());
        assertTrue(fakeRedis.getPublishedEvents(2001L).get(0).contains("\"type\":\"APPLICATION_SCORED\""));
        assertTrue(fakeRedis.getPublishedEvents(2001L).get(0).contains("\"rank\":1"));
        assertTrue(fakeRedis.getPublishedEvents(2001L).get(1).contains("\"type\":\"TOP_CHANGED\""));
        assertTrue(fakeRedis.getPublishedEvents(2001L).get(1).contains("Nour Adel"));
    }

    @Test
    void ignoresDuplicateApplicationWithoutMutatingCountersOrHistogram() {
        RankedApplicationRecord record = sampleRecord("app-dup", 2001L, "Sara Ali", "84.00", 1, false, Set.of("python"));
        AtomicScoreUpdateResult first = updater.applyScoredApplication(record, Instant.parse("2026-12-16T10:01:00Z"));
        AtomicScoreUpdateResult duplicate = updater.applyScoredApplication(record, Instant.parse("2026-12-16T10:02:00Z"));

        assertEquals(AtomicScoreUpdateStatus.APPLIED_NEW, first.status());
        assertEquals(AtomicScoreUpdateStatus.IGNORED_DUPLICATE, duplicate.status());
        assertFalse(duplicate.wasApplied());
        assertFalse(duplicate.topChanged());
        // a duplicate emits nothing: still only APPLICATION_SCORED + TOP_CHANGED from the first apply

        assertEquals(1L, fakeRedis.getJobCounter(2001L, "scored"));
        assertEquals(1L, fakeRedis.getHistogramCount(2001L, "80-90"));
        assertEquals(1L, fakeRedis.getSkillCount(2001L, "python"));
        assertEquals(2, fakeRedis.getChanges(2001L).size());
    }

    @Test
    void rejectsStaleVersionAgainstApplicationAndJobVersion() {
        RankedApplicationRecord v2 = sampleRecord("app-v", 2001L, "Omar", "78.00", 2, false, Set.of("java"));
        updater.applyScoredApplication(v2, Instant.parse("2026-12-16T10:03:00Z"));

        RankedApplicationRecord staleApp = sampleRecord("app-v", 2001L, "Omar", "99.00", 1, false, Set.of("java"));
        AtomicScoreUpdateResult staleResult = updater.applyScoredApplication(staleApp, Instant.parse("2026-12-16T10:04:00Z"));

        assertEquals(AtomicScoreUpdateStatus.IGNORED_STALE_VERSION, staleResult.status());
        assertFalse(staleResult.wasApplied());
        assertEquals("78.00", fakeRedis.getAppField("app-v", "score"));

        fakeRedis.setJobVersion(2001L, 3);
        RankedApplicationRecord staleForJob = sampleRecord("app-new-stale", 2001L, "Lina", "95.00", 2, false, Set.of("java"));
        AtomicScoreUpdateResult staleJobResult = updater.applyScoredApplication(staleForJob, Instant.parse("2026-12-16T10:05:00Z"));

        assertEquals(AtomicScoreUpdateStatus.IGNORED_STALE_VERSION, staleJobResult.status());
        assertEquals(1L, fakeRedis.getJobCounter(2001L, "scored"));
    }

    @Test
    void preservesPreviousStateOnForcedFailureRollback() {
        RankedApplicationRecord initial = sampleRecord("app-safe", 2001L, "Mona", "72.00", 1, false, Set.of("redis"));
        updater.applyScoredApplication(initial, Instant.parse("2026-12-16T10:06:00Z"));

        fakeRedis.failNextExecution();
        RankedApplicationRecord failing = sampleRecord("app-fail", 2001L, "Karim", "96.00", 1, false, Set.of("kafka"));
        assertThrows(QueryTimeoutException.class, () -> updater.applyScoredApplication(failing, Instant.parse("2026-12-16T10:07:00Z")));

        assertEquals(1L, fakeRedis.getJobCounter(2001L, "scored"));
        assertEquals(1L, fakeRedis.getTotalHistogramSum(2001L));
        assertEquals(0L, fakeRedis.getSkillCount(2001L, "kafka"));
        assertEquals(1, fakeRedis.getExactRankCount(2001L));
    }

    @Test
    void maintainsHistogramAndCounterInvariantsAcrossRescoreAndKnockoutTransitions() {
        RankedApplicationRecord v1 = sampleRecord("app-r1", 2001L, "Tarek", "45.00", 1, false, Set.of("python"));
        updater.applyScoredApplication(v1, Instant.parse("2026-12-16T10:08:00Z"));

        RankedApplicationRecord v2 = sampleRecord("app-r1", 2001L, "Tarek", "88.00", 2, true, Set.of("python", "docker"));
        AtomicScoreUpdateResult rescore = updater.applyScoredApplication(v2, Instant.parse("2026-12-16T10:09:00Z"));

        assertEquals(AtomicScoreUpdateStatus.APPLIED_RESCORE, rescore.status());
        assertEquals("80-90", rescore.histogramBucket());
        assertEquals("40-50", rescore.previousHistogramBucket());
        assertEquals(1L, fakeRedis.getJobCounter(2001L, "scored"));
        assertEquals(1L, fakeRedis.getJobCounter(2001L, "knocked_out"));
        assertEquals(0L, fakeRedis.getHistogramCount(2001L, "40-50"));
        assertEquals(1L, fakeRedis.getHistogramCount(2001L, "80-90"));
        assertEquals(1L, fakeRedis.getTotalHistogramSum(2001L));
        assertEquals(0, fakeRedis.getExactRankCount(2001L));
        assertEquals(1, fakeRedis.getExactKoCount(2001L));

        RankedApplicationRecord v3 = sampleRecord("app-r1", 2001L, "Tarek", "91.00", 3, false, Set.of("docker"));
        updater.applyScoredApplication(v3, Instant.parse("2026-12-16T10:10:00Z"));

        assertEquals(1L, fakeRedis.getJobCounter(2001L, "scored"));
        assertEquals(0L, fakeRedis.getJobCounter(2001L, "knocked_out"));
        assertEquals(0L, fakeRedis.getHistogramCount(2001L, "80-90"));
        assertEquals(1L, fakeRedis.getHistogramCount(2001L, "90-100"));
        assertEquals(1L, fakeRedis.getTotalHistogramSum(2001L));
        assertEquals(0L, fakeRedis.getSkillCount(2001L, "python"));
        assertEquals(1L, fakeRedis.getSkillCount(2001L, "docker"));
    }

    @Test
    void masksCandidateNamesInTopChangedWhenBlindReviewIsEnabled() {
        fakeRedis.initJob(3001L, 1, 5, true);
        RankedApplicationRecord record = sampleRecord("app-blind-1", 3001L, "Secret Name", "94.00", 1, false, Set.of("java"));

        AtomicScoreUpdateResult result = updater.applyScoredApplication(record, Instant.parse("2026-12-16T10:11:00Z"));

        assertTrue(result.topChanged());
        String event = fakeRedis.getPublishedEvents(3001L).stream()
                .filter(e -> e.contains("\"type\":\"TOP_CHANGED\"")).findFirst().orElseThrow();
        assertTrue(event.contains("Candidate app-blind-1"));
        // APPLICATION_SCORED carries no name at all
        assertTrue(fakeRedis.getPublishedEvents(3001L).stream().noneMatch(e -> e.contains("Secret Name")));
        assertFalse(event.contains("Secret Name"));
    }

    @Test
    void preservesExactCountersAndHistogramSumsUnderConcurrentUpdates() throws Exception {
        int uniqueApps = 40;
        int workers = 8;
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<AtomicScoreUpdateResult>> futures = new ArrayList<>();

        for (int i = 0; i < uniqueApps; i++) {
            final int idx = i;
            String score = String.format("%d.50", (idx * 2) % 99);
            boolean ko = (idx % 5 == 0);
            RankedApplicationRecord rec = sampleRecord("app-c-" + idx, 2001L, "Candidate " + idx, score, 1, ko, Set.of("python"));
            for (int dup = 0; dup < 2; dup++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return updater.applyScoredApplication(rec, Instant.parse("2026-12-16T10:12:00Z"));
                }));
            }
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();

        int applied = 0;
        int duplicates = 0;
        for (Future<AtomicScoreUpdateResult> future : futures) {
            AtomicScoreUpdateResult res = future.get(5, TimeUnit.SECONDS);
            if (res.status() == AtomicScoreUpdateStatus.APPLIED_NEW) {
                applied++;
            } else if (res.status() == AtomicScoreUpdateStatus.IGNORED_DUPLICATE) {
                duplicates++;
            }
        }
        pool.shutdownNow();

        assertEquals(uniqueApps, applied);
        assertEquals(uniqueApps, duplicates);
        assertEquals(uniqueApps, fakeRedis.getJobCounter(2001L, "scored"));
        assertEquals(uniqueApps / 5, fakeRedis.getJobCounter(2001L, "knocked_out"));
        assertEquals(uniqueApps, fakeRedis.getTotalHistogramSum(2001L));
        assertEquals(uniqueApps, fakeRedis.getSkillCount(2001L, "python"));
        assertEquals(uniqueApps - (uniqueApps / 5), fakeRedis.getExactRankCount(2001L));
        assertEquals(uniqueApps / 5, fakeRedis.getExactKoCount(2001L));
    }

    private static RankedApplicationRecord sampleRecord(
            String appId,
            long jobId,
            String name,
            String score,
            int version,
            boolean knockedOut,
            Set<String> skills
    ) {
        return new RankedApplicationRecord(
                appId,
                jobId,
                name,
                new BigDecimal(score),
                Instant.parse("2026-12-16T09:00:00Z"),
                Decision.NEW,
                version,
                knockedOut,
                skills,
                new ScoreBreakdown(0.8, 0.9, 1.0, 0.5),
                new ArrayList<>(skills),
                List.of()
        );
    }

    private static final class InMemoryAtomicRedisTemplate extends StringRedisTemplate {
        private final Map<String, Map<String, String>> hashes = new HashMap<>();
        private final Map<String, TreeSet<String>> exactZsets = new HashMap<>();
        private final Map<String, String> strings = new HashMap<>();
        private final Map<String, List<String>> lists = new HashMap<>();
        private final Map<String, List<String>> published = new HashMap<>();
        private final Set<String> jobIds = new HashSet<>();
        private final AtomicBoolean failNext = new AtomicBoolean(false);

        synchronized void initJob(long jobId, int version, int topN, boolean blindReview) {
            Map<String, String> jobHash = hashes.computeIfAbsent("job:" + jobId, k -> new HashMap<>());
            jobHash.put("version", String.valueOf(version));
            jobHash.put("top_n", String.valueOf(topN));
            jobHash.put("blind_review", String.valueOf(blindReview));
            jobHash.put("change_seq", "0");
            jobHash.put("scored", "0");
            jobHash.put("knocked_out", "0");
            jobIds.add(String.valueOf(jobId));
        }

        synchronized void setJobVersion(long jobId, int version) {
            hashes.computeIfAbsent("job:" + jobId, k -> new HashMap<>()).put("version", String.valueOf(version));
        }

        void failNextExecution() {
            failNext.set(true);
        }

        @Override
        @SuppressWarnings("unchecked")
        public synchronized <T> T execute(RedisScript<T> script, List<String> keys, Object... args) {
            if (failNext.compareAndSet(true, false)) {
                throw new QueryTimeoutException("Simulated atomic Redis script failure");
            }

            String jobKey = keys.get(0);
            String exactRankKey = keys.get(2);
            String exactKoKey = keys.get(4);
            String appKey = keys.get(5);
            String histKey = keys.get(6);
            String skillsKey = keys.get(7);
            String topKey = keys.get(8);
            String changesKey = keys.get(9);

            String jobId = String.valueOf(args[0]);
            String appId = String.valueOf(args[1]);
            String candidateName = String.valueOf(args[2]);
            String scoreStr = String.valueOf(args[3]);
            String newRankMember = String.valueOf(args[5]);
            String appliedAt = String.valueOf(args[6]);
            String incomingDecision = String.valueOf(args[7]);
            int newVersion = Integer.parseInt(String.valueOf(args[8]));
            boolean newKo = Boolean.parseBoolean(String.valueOf(args[9]));
            String newBucket = String.valueOf(args[14]);
            String newSkillsCsv = String.valueOf(args[15]);
            String scoredAt = String.valueOf(args[16]);
            String pubChannel = String.valueOf(args[17]);
            int defaultTopN = Integer.parseInt(String.valueOf(args[18]));
            int maxChanges = Integer.parseInt(String.valueOf(args[19]));

            Map<String, String> jobHash = hashes.computeIfAbsent(jobKey, k -> new HashMap<>());
            long curSeq = Long.parseLong(jobHash.getOrDefault("change_seq", "0"));
            if (jobHash.containsKey("version") && newVersion < Integer.parseInt(jobHash.get("version"))) {
                return (T) List.of("IGNORED_STALE_VERSION", curSeq, 0L, "", "");
            }

            Map<String, String> appHash = hashes.computeIfAbsent(appKey, k -> new HashMap<>());
            boolean isRescore = false;
            if (appHash.containsKey("scored_version")) {
                int prevVersion = Integer.parseInt(appHash.get("scored_version"));
                if (newVersion < prevVersion) {
                    return (T) List.of("IGNORED_STALE_VERSION", curSeq, 0L, "", "");
                }
                if (newVersion == prevVersion) {
                    return (T) List.of("IGNORED_DUPLICATE", curSeq, 0L, "", "");
                }
                isRescore = true;
            }

            String prevRankMember = appHash.get("rank_member");
            boolean prevKo = Boolean.parseBoolean(appHash.getOrDefault("knocked_out", "false"));
            String prevBucket = appHash.getOrDefault("hist_bucket", "");
            String prevSkillsCsv = appHash.getOrDefault("skills_csv", "");
            String effectiveDecision = (isRescore && appHash.containsKey("decision")) ? appHash.get("decision") : incomingDecision;

            TreeSet<String> rankSet = exactZsets.computeIfAbsent(exactRankKey, k -> new TreeSet<>());
            TreeSet<String> koSet = exactZsets.computeIfAbsent(exactKoKey, k -> new TreeSet<>());

            if (prevRankMember != null && !prevRankMember.equals(newRankMember)) {
                rankSet.remove(prevRankMember);
                koSet.remove(prevRankMember);
            }

            if (newKo) {
                rankSet.remove(newRankMember);
                koSet.add(newRankMember);
            } else {
                koSet.remove(newRankMember);
                rankSet.add(newRankMember);
            }

            appHash.put("application_id", appId);
            appHash.put("job_id", jobId);
            appHash.put("candidate_name", candidateName);
            appHash.put("score", scoreStr);
            appHash.put("applied_at", appliedAt);
            appHash.put("decision", effectiveDecision);
            appHash.put("scored_version", String.valueOf(newVersion));
            appHash.put("knocked_out", String.valueOf(newKo));
            appHash.put("skills_csv", newSkillsCsv);
            appHash.put("rank_member", newRankMember);
            appHash.put("hist_bucket", newBucket);
            appHash.put("processing_status", "SCORED");
            appHash.put("scored_at", scoredAt);

            Map<String, String> histHash = hashes.computeIfAbsent(histKey, k -> new HashMap<>());
            if (!isRescore) {
                hincrby(histHash, newBucket, 1);
            } else if (!prevBucket.equals(newBucket)) {
                if (!prevBucket.isEmpty()) {
                    hincrbyFloorZero(histHash, prevBucket, -1);
                }
                hincrby(histHash, newBucket, 1);
            }

            Map<String, String> skillsHash = hashes.computeIfAbsent(skillsKey, k -> new HashMap<>());
            if (!isRescore) {
                adjustSkills(skillsHash, newSkillsCsv, 1);
            } else if (!prevSkillsCsv.equals(newSkillsCsv)) {
                adjustSkills(skillsHash, prevSkillsCsv, -1);
                adjustSkills(skillsHash, newSkillsCsv, 1);
            }

            jobIds.add(jobId);
            if (!isRescore) {
                hincrby(jobHash, "scored", 1);
                if (newKo) {
                    hincrby(jobHash, "knocked_out", 1);
                }
            } else {
                if (!prevKo && newKo) {
                    hincrby(jobHash, "knocked_out", 1);
                } else if (prevKo && !newKo) {
                    hincrbyFloorZero(jobHash, "knocked_out", -1);
                }
            }

            int topN = Integer.parseInt(jobHash.getOrDefault("top_n", String.valueOf(defaultTopN)));
            boolean blindReview = Boolean.parseBoolean(jobHash.getOrDefault("blind_review", "false"));
            List<String> topParts = new ArrayList<>();
            int rank = 0;
            for (String member : rankSet) {
                if (rank >= topN) {
                    break;
                }
                rank++;
                String memberAppId = LeaderboardKeyCodec.extractApplicationId(member);
                Map<String, String> memberHash = hashes.getOrDefault("app:" + memberAppId, Map.of());
                String displayName = blindReview
                        ? "Candidate " + memberAppId
                        : memberHash.getOrDefault("candidate_name", "");
                String memberScore = memberHash.getOrDefault("score", "0.00");
                topParts.add("{\"rank\":" + rank
                        + ",\"application_id\":\"" + memberAppId
                        + "\",\"name\":\"" + displayName
                        + "\",\"score\":" + new BigDecimal(memberScore).doubleValue() + "}");
            }

            String newTopJson = "[" + String.join(",", topParts) + "]";
            long topChanged = 0L;
            long resultSeq = curSeq;

            // Mirrors the Lua script: one APPLICATION_SCORED per applied score, before TOP_CHANGED.
            String scoredRank = "null";
            if (!newKo) {
                int position = 0;
                for (String member : rankSet) {
                    position++;
                    if (member.equals(newRankMember)) {
                        scoredRank = String.valueOf(position);
                        break;
                    }
                }
            }
            resultSeq = hincrby(jobHash, "change_seq", 1);
            String scoredEvent = "{\"seq\":" + resultSeq
                    + ",\"type\":\"APPLICATION_SCORED\",\"ts\":\"" + scoredAt
                    + "\",\"application_id\":\"" + appId
                    + "\",\"score\":" + new BigDecimal(scoreStr).doubleValue()
                    + ",\"rank\":" + scoredRank
                    + ",\"knocked_out\":" + newKo + "}";
            List<String> scoredList = lists.computeIfAbsent(changesKey, k -> new ArrayList<>());
            scoredList.add(scoredEvent);
            while (scoredList.size() > maxChanges) {
                scoredList.remove(0);
            }
            published.computeIfAbsent(pubChannel, k -> new ArrayList<>()).add(scoredEvent);
            if (!newTopJson.equals(strings.get(topKey))) {
                strings.put(topKey, newTopJson);
                resultSeq = hincrby(jobHash, "change_seq", 1);
                String eventJson = "{\"seq\":" + resultSeq
                        + ",\"type\":\"TOP_CHANGED\",\"ts\":\"" + scoredAt
                        + "\",\"top\":" + newTopJson + "}";
                List<String> changeList = lists.computeIfAbsent(changesKey, k -> new ArrayList<>());
                changeList.add(eventJson);
                while (changeList.size() > maxChanges) {
                    changeList.remove(0);
                }
                published.computeIfAbsent(pubChannel, k -> new ArrayList<>()).add(eventJson);
                topChanged = 1L;
            }

            String status = isRescore ? "APPLIED_RESCORE" : "APPLIED_NEW";
            return (T) List.of(status, resultSeq, topChanged, newBucket, isRescore ? prevBucket : "");
        }

        private static long hincrby(Map<String, String> map, String field, long delta) {
            long updated = Long.parseLong(map.getOrDefault(field, "0")) + delta;
            map.put(field, String.valueOf(updated));
            return updated;
        }

        private static void hincrbyFloorZero(Map<String, String> map, String field, long delta) {
            long updated = Math.max(0L, Long.parseLong(map.getOrDefault(field, "0")) + delta);
            map.put(field, String.valueOf(updated));
        }

        private static void adjustSkills(Map<String, String> skillsHash, String csv, long delta) {
            if (csv == null || csv.isEmpty()) {
                return;
            }
            for (String skill : csv.split(",")) {
                if (!skill.isEmpty()) {
                    hincrbyFloorZero(skillsHash, skill, delta);
                }
            }
        }

        synchronized long getJobCounter(long jobId, String field) {
            return Long.parseLong(hashes.getOrDefault("job:" + jobId, Map.of()).getOrDefault(field, "0"));
        }

        synchronized long getHistogramCount(long jobId, String bucket) {
            return Long.parseLong(hashes.getOrDefault("job:" + jobId + ":hist", Map.of()).getOrDefault(bucket, "0"));
        }

        synchronized long getTotalHistogramSum(long jobId) {
            long sum = 0L;
            for (String val : hashes.getOrDefault("job:" + jobId + ":hist", Map.of()).values()) {
                sum += Long.parseLong(val);
            }
            return sum;
        }

        synchronized long getSkillCount(long jobId, String skill) {
            return Long.parseLong(hashes.getOrDefault("job:" + jobId + ":skills", Map.of()).getOrDefault(skill, "0"));
        }

        synchronized String getAppField(String appId, String field) {
            return hashes.getOrDefault("app:" + appId, Map.of()).get(field);
        }

        synchronized List<String> getChanges(long jobId) {
            return Collections.unmodifiableList(new ArrayList<>(lists.getOrDefault("job:" + jobId + ":changes", List.of())));
        }

        synchronized List<String> getPublishedEvents(long jobId) {
            return Collections.unmodifiableList(new ArrayList<>(published.getOrDefault("job:" + jobId + ":pub", List.of())));
        }

        synchronized int getExactRankCount(long jobId) {
            return exactZsets.getOrDefault("job:" + jobId + ":rank:exact", new TreeSet<>()).size();
        }

        synchronized int getExactKoCount(long jobId) {
            return exactZsets.getOrDefault("job:" + jobId + ":ko:exact", new TreeSet<>()).size();
        }
    }
}
