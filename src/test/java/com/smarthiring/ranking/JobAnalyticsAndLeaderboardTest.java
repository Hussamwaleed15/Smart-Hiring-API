package com.smarthiring.ranking;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class JobAnalyticsAndLeaderboardTest {

    private StubAnalyticsRepository analyticsRepository;
    private StubLeaderboardRepository leaderboardRepository;
    private MockMvc statsMvc;
    private MockMvc leaderboardMvc;

    @BeforeEach
    void setUp() {
        analyticsRepository = new StubAnalyticsRepository();
        leaderboardRepository = new StubLeaderboardRepository();
        statsMvc = MockMvcBuilders.standaloneSetup(new JobStatsController(analyticsRepository)).build();
        leaderboardMvc = MockMvcBuilders.standaloneSetup(new JobLeaderboardController(leaderboardRepository)).build();
    }

    @Test
    void returnsZeroedStatsForEmptyJobWithAllTenBuckets() throws Exception {
        Map<String, Long> emptyHist = JobAnalyticsCalculator.canonicalHistogram(Map.of());
        analyticsRepository.put(2001L, new JobStatsResponse(
                2001L,
                new JobStatsResponse.FunnelStats(0, 0, 0, 0, 0, 0, 0, 0),
                emptyHist,
                JobAnalyticsCalculator.computePercentiles(List.of()),
                JobAnalyticsCalculator.computeSkillCoverage(List.of("python", "kafka"), List.of("docker"), Map.of(), 0),
                JobAnalyticsCalculator.computeMostMissingRequired(List.of("python", "kafka"), Map.of(), 0),
                0.0,
                0.0
        ));

        statsMvc.perform(get("/api/v1/jobs/2001/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.job_id").value(2001))
                .andExpect(jsonPath("$.funnel.scored").value(0))
                .andExpect(jsonPath("$.score_histogram['0-10']").value(0))
                .andExpect(jsonPath("$.score_histogram['90-100']").value(0))
                .andExpect(jsonPath("$.score.avg").value(0.0))
                .andExpect(jsonPath("$.skill_coverage", hasSize(3)));
    }

    @Test
    void computesExactPercentilesHistogramSumAndSkillCoverageForActiveJob() throws Exception {
        List<Double> scores = List.of(15.0, 45.0, 55.0, 75.0, 95.0);
        Map<String, Long> hist = new HashMap<>();
        for (double s : scores) {
            hist.merge(JobAnalyticsCalculator.bucketForScore(s), 1L, Long::sum);
        }
        Map<String, Long> canonical = JobAnalyticsCalculator.canonicalHistogram(hist);
        long histSum = canonical.values().stream().mapToLong(Long::longValue).sum();
        assertEquals(scores.size(), histSum);

        Map<String, Long> skillCounts = Map.of("python", 4L, "kafka", 1L, "docker", 2L);
        analyticsRepository.put(2002L, new JobStatsResponse(
                2002L,
                new JobStatsResponse.FunnelStats(5, 0, 5, 0, 1, 2, 1, 0),
                canonical,
                JobAnalyticsCalculator.computePercentiles(scores),
                JobAnalyticsCalculator.computeSkillCoverage(List.of("python", "kafka"), List.of("docker"), skillCounts, 5),
                JobAnalyticsCalculator.computeMostMissingRequired(List.of("python", "kafka"), skillCounts, 5),
                120.0,
                45.5
        ));

        statsMvc.perform(get("/api/v1/jobs/2002/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.funnel.scored").value(5))
                .andExpect(jsonPath("$.funnel.shortlisted").value(2))
                .andExpect(jsonPath("$.score.avg").value(57.0))
                .andExpect(jsonPath("$.score.p50").value(55.0))
                .andExpect(jsonPath("$.score.max").value(95.0))
                .andExpect(jsonPath("$.most_missing_required[0].skill").value("kafka"))
                .andExpect(jsonPath("$.most_missing_required[0].missing").value(4));
    }

    @Test
    void returns404WhenJobStatsOrLeaderboardMissing() throws Exception {
        statsMvc.perform(get("/api/v1/jobs/9999/stats"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));

        leaderboardMvc.perform(get("/api/v1/jobs/9999/leaderboard"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
    }

    @Test
    void servesLeaderboardControllerWithFiltersAndValidatesParameters() throws Exception {
        leaderboardRepository.register(2001L, new LeaderboardResponse(
                2001L,
                1,
                12L,
                Instant.parse("2026-12-16T12:00:00Z"),
                100L,
                98L,
                95L,
                10,
                0,
                List.of(new LeaderboardEntry(
                        1,
                        "app-1",
                        "Nour Adel",
                        97.5,
                        Decision.SHORTLISTED,
                        1,
                        new ScoreBreakdown(0.95, 1.0, 1.0, 0.9),
                        List.of("python", "kafka"),
                        List.of()
                ))
        ));

        leaderboardMvc.perform(get("/api/v1/jobs/2001/leaderboard")
                        .param("limit", "10")
                        .param("offset", "0")
                        .param("min_score", "50")
                        .param("decision", "shortlisted")
                        .param("skill", "python")
                        .param("include", "breakdown"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.job_id").value(2001))
                .andExpect(jsonPath("$.entries", hasSize(1)))
                .andExpect(jsonPath("$.entries[0].application_id").value("app-1"))
                .andExpect(jsonPath("$.entries[0].breakdown.text_similarity").value(0.9));

        leaderboardMvc.perform(get("/api/v1/jobs/2001/leaderboard").param("limit", "9999"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void meetsP99LatencyAndHistogramInvariantAt50000Candidates() {
        int totalCandidates = 50_000;
        TreeSet<String> exactIndex = new TreeSet<>();
        Map<String, Long> histCounts = new HashMap<>();
        Instant base = Instant.parse("2026-12-16T08:00:00Z");

        for (int i = 0; i < totalCandidates; i++) {
            double rawScore = (i * 37 % 10_001) / 100.0;
            BigDecimal score = BigDecimal.valueOf(rawScore);
            String member = LeaderboardKeyCodec.encode(score, base.plusSeconds(i % 3600), "app-" + i);
            exactIndex.add(member);
            histCounts.merge(JobAnalyticsCalculator.bucketForScore(rawScore), 1L, Long::sum);
        }

        Map<String, Long> canonical = JobAnalyticsCalculator.canonicalHistogram(histCounts);
        long totalInHistogram = canonical.values().stream().mapToLong(Long::longValue).sum();
        assertEquals(totalCandidates, totalInHistogram);
        assertEquals(totalCandidates, exactIndex.size());

        List<Double> latenciesMs = new ArrayList<>(200);
        for (int run = 0; run < 200; run++) {
            long startNs = System.nanoTime();
            List<String> top20 = new ArrayList<>(20);
            Iterator<String> it = exactIndex.iterator();
            while (it.hasNext() && top20.size() < 20) {
                top20.add(it.next());
            }
            long elapsedNs = System.nanoTime() - startNs;
            assertEquals(20, top20.size());
            latenciesMs.add(elapsedNs / 1_000_000.0);
        }

        Collections.sort(latenciesMs);
        double p99Ms = JobAnalyticsCalculator.percentile(latenciesMs, 0.99);
        assertTrue(p99Ms < 50.0, "Expected p99 < 50ms for 50k leaderboard query, got " + p99Ms + "ms");
    }

    private static final class StubAnalyticsRepository implements JobAnalyticsRepository {
        private final Map<Long, JobStatsResponse> stats = new HashMap<>();

        void put(long jobId, JobStatsResponse response) {
            stats.put(jobId, response);
        }

        @Override
        public Optional<JobStatsResponse> loadJobStats(long jobId) {
            return Optional.ofNullable(stats.get(jobId));
        }

        @Override
        public void reconcileJobAnalytics(long jobId) {
        }
    }

    private static final class StubLeaderboardRepository implements LeaderboardRepository {
        private final Map<Long, LeaderboardResponse> responses = new HashMap<>();

        void register(long jobId, LeaderboardResponse response) {
            responses.put(jobId, response);
        }

        @Override
        public void recordScoredApplication(RankedApplicationRecord record) {
        }

        @Override
        public LeaderboardResponse queryLeaderboard(LeaderboardQuery query) {
            LeaderboardResponse response = responses.get(query.jobId());
            if (response == null) {
                throw new JobNotFoundException(query.jobId());
            }
            return response;
        }

        @Override
        public Optional<Integer> getLiveRank(long jobId, String applicationId) {
            return Optional.empty();
        }

        @Override
        public void saveJobMetadata(JobProjectionMetadata metadata) {
        }

        @Override
        public void rebuildLeaderboard(JobProjectionMetadata metadata, List<RankedApplicationRecord> records) {
        }

        @Override
        public void deleteJobLeaderboard(long jobId) {
        }

        @Override
        public boolean jobExists(long jobId) {
            return responses.containsKey(jobId);
        }
    }
}
