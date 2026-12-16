package com.smarthiring.applications;

import com.smarthiring.ranking.JobProjectionMetadata;
import com.smarthiring.ranking.LeaderboardQuery;
import com.smarthiring.ranking.LeaderboardRepository;
import com.smarthiring.ranking.LeaderboardResponse;
import com.smarthiring.ranking.RankedApplicationRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApplicationQueryControllerTest {

    private InMemoryQueryRepository queryRepository;
    private InMemoryLeaderboardStub leaderboardRepository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        queryRepository = new InMemoryQueryRepository();
        leaderboardRepository = new InMemoryLeaderboardStub();
        ApplicationQueryService service = new ApplicationQueryService(queryRepository, leaderboardRepository, null);
        mockMvc = MockMvcBuilders.standaloneSetup(new ApplicationQueryController(service)).build();
    }

    @Test
    void returnsAcceptedQueuedApplicationImmediatelyWithNullScoringFields() throws Exception {
        queryRepository.addJob(2001L);
        queryRepository.save(new ApplicationViewResponse(
                "run1-2001-000001",
                2001L,
                new CandidateDto("Sara Ali", "sara@example.com", "+201000000001", "Cairo"),
                List.of("python", "kafka"),
                new BigDecimal("4.0"),
                EducationLevel.BACHELOR,
                ProcessingStatus.QUEUED,
                null,
                null,
                null,
                null,
                null,
                false,
                ApplicationDecision.NEW,
                1,
                null,
                Instant.parse("2026-12-16T08:00:00Z"),
                null
        ));

        mockMvc.perform(get("/api/v1/applications/run1-2001-000001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.application_id").value("run1-2001-000001"))
                .andExpect(jsonPath("$.processing_status").value("QUEUED"))
                .andExpect(jsonPath("$.candidate.name").value("Sara Ali"))
                .andExpect(jsonPath("$.candidate.email").value("sara@example.com"))
                .andExpect(jsonPath("$.score").value(nullValue()))
                .andExpect(jsonPath("$.rank").value(nullValue()))
                .andExpect(jsonPath("$.breakdown").value(nullValue()));
    }

    @Test
    void returnsScoredApplicationWithLiveRankFromLeaderboard() throws Exception {
        queryRepository.addJob(2001L);
        queryRepository.save(scoredView(
                "run1-2001-000002",
                2001L,
                "Nour Adel",
                "nour@example.com",
                new BigDecimal("94.50"),
                false,
                ApplicationDecision.SHORTLISTED,
                List.of("python", "kafka"),
                Instant.parse("2026-12-16T08:05:00Z")
        ));
        leaderboardRepository.setRank(2001L, "run1-2001-000002", 3);

        mockMvc.perform(get("/api/v1/applications/run1-2001-000002"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.processing_status").value("SCORED"))
                .andExpect(jsonPath("$.score").value(94.5))
                .andExpect(jsonPath("$.rank").value(3))
                .andExpect(jsonPath("$.decision").value("SHORTLISTED"))
                .andExpect(jsonPath("$.candidate.email").value("nour@example.com"));
    }

    @Test
    void returns404WhenApplicationDoesNotExist() throws Exception {
        mockMvc.perform(get("/api/v1/applications/missing-id"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("APPLICATION_NOT_FOUND"));
    }

    @Test
    void returns404WhenSearchingUnknownJob() throws Exception {
        mockMvc.perform(get("/api/v1/jobs/9999/applications"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
    }

    @Test
    void filtersByDecisionSkillsQueryTextAndPaginatesAccurately() throws Exception {
        queryRepository.addJob(2001L);
        queryRepository.save(scoredView(
                "a1", 2001L, "Sara Ali", "sara@example.com", new BigDecimal("91.00"),
                false, ApplicationDecision.SHORTLISTED, List.of("python", "kafka"), Instant.parse("2026-12-16T08:01:00Z")
        ));
        queryRepository.save(scoredView(
                "a2", 2001L, "Sara Hassan", "shassan@example.com", new BigDecimal("85.00"),
                false, ApplicationDecision.SHORTLISTED, List.of("python"), Instant.parse("2026-12-16T08:02:00Z")
        ));
        queryRepository.save(scoredView(
                "a3", 2001L, "Omar Tarek", "omar@example.com", new BigDecimal("96.00"),
                true, ApplicationDecision.NEW, List.of("python", "kafka"), Instant.parse("2026-12-16T08:03:00Z")
        ));

        mockMvc.perform(get("/api/v1/jobs/2001/applications")
                        .param("decision", "shortlisted")
                        .param("processing_status", "scored")
                        .param("min_score", "80")
                        .param("skill", "python")
                        .param("skill", "kafka")
                        .param("knocked_out", "false")
                        .param("q", "SARA")
                        .param("sort", "score")
                        .param("limit", "10")
                        .param("offset", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.job_id").value(2001))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.applications", hasSize(1)))
                .andExpect(jsonPath("$.applications[0].application_id").value("a1"))
                .andExpect(jsonPath("$.applications[0].candidate.email").value("sara@example.com"));
    }

    @Test
    void supportsSortingByNameAndAppliedAtWithLimitOffset() throws Exception {
        queryRepository.addJob(2001L);
        queryRepository.save(scoredView(
                "a1", 2001L, "Ziad", "ziad@example.com", new BigDecimal("70.00"),
                false, ApplicationDecision.NEW, List.of("java"), Instant.parse("2026-12-16T08:01:00Z")
        ));
        queryRepository.save(scoredView(
                "a2", 2001L, "Ali", "ali@example.com", new BigDecimal("80.00"),
                false, ApplicationDecision.NEW, List.of("java"), Instant.parse("2026-12-16T08:05:00Z")
        ));
        queryRepository.save(scoredView(
                "a3", 2001L, "Mona", "mona@example.com", new BigDecimal("90.00"),
                false, ApplicationDecision.NEW, List.of("java"), Instant.parse("2026-12-16T08:03:00Z")
        ));

        mockMvc.perform(get("/api/v1/jobs/2001/applications")
                        .param("sort", "name")
                        .param("limit", "1")
                        .param("offset", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.applications", hasSize(1)))
                .andExpect(jsonPath("$.applications[0].candidate.name").value("Mona"));

        mockMvc.perform(get("/api/v1/jobs/2001/applications")
                        .param("sort", "applied_at")
                        .param("limit", "1")
                        .param("offset", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applications[0].application_id").value("a1"));
    }

    private static ApplicationViewResponse scoredView(
            String appId,
            long jobId,
            String name,
            String email,
            BigDecimal score,
            boolean knockedOut,
            ApplicationDecision decision,
            List<String> skills,
            Instant appliedAt
    ) {
        return new ApplicationViewResponse(
                appId,
                jobId,
                new CandidateDto(name, email, null, "Cairo"),
                skills,
                new BigDecimal("3.0"),
                EducationLevel.BACHELOR,
                ProcessingStatus.SCORED,
                score,
                null,
                new ScoreBreakdownDto(new BigDecimal("0.9"), new BigDecimal("1.0"), new BigDecimal("1.0"), new BigDecimal("0.6")),
                skills,
                List.of(),
                knockedOut,
                decision,
                1,
                1,
                appliedAt,
                appliedAt.plusSeconds(2)
        );
    }

    private static final class InMemoryQueryRepository implements ApplicationQueryRepository {
        private final Set<Long> jobs = new HashSet<>();
        private final Map<String, ApplicationViewResponse> apps = new HashMap<>();

        void addJob(long jobId) {
            jobs.add(jobId);
        }

        void save(ApplicationViewResponse view) {
            apps.put(view.applicationId(), view);
        }

        @Override
        public boolean jobExists(long jobId) {
            return jobs.contains(jobId);
        }

        @Override
        public Optional<ApplicationViewResponse> findByApplicationId(String applicationId) {
            return Optional.ofNullable(apps.get(applicationId));
        }

        @Override
        public ApplicationSearchResponse searchByJob(ApplicationSearchCriteria criteria) {
            List<ApplicationViewResponse> filtered = new ArrayList<>();
            for (ApplicationViewResponse app : apps.values()) {
                if (app.jobId() != criteria.jobId()) {
                    continue;
                }
                if (criteria.decision().isPresent() && app.decision() != criteria.decision().get()) {
                    continue;
                }
                if (criteria.processingStatus().isPresent() && app.processingStatus() != criteria.processingStatus().get()) {
                    continue;
                }
                if (criteria.minScore().compareTo(BigDecimal.ZERO) > 0
                        && (app.score() == null || app.score().compareTo(criteria.minScore()) < 0)) {
                    continue;
                }
                if (!app.skills().containsAll(criteria.requiredSkills())) {
                    continue;
                }
                if (criteria.knockedOut().isPresent() && app.knockedOut() != criteria.knockedOut().get()) {
                    continue;
                }
                if (criteria.queryText().isPresent()) {
                    String q = criteria.queryText().get().toLowerCase(Locale.ROOT);
                    String name = app.candidate().name() == null ? "" : app.candidate().name().toLowerCase(Locale.ROOT);
                    String email = app.candidate().email() == null ? "" : app.candidate().email().toLowerCase(Locale.ROOT);
                    if (!name.contains(q) && !email.contains(q)) {
                        continue;
                    }
                }
                filtered.add(app);
            }

            Comparator<ApplicationViewResponse> comparator = switch (criteria.sort()) {
                case SCORE -> Comparator.comparing(
                                (ApplicationViewResponse v) -> v.score(),
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(ApplicationViewResponse::appliedAt)
                        .thenComparing(ApplicationViewResponse::applicationId);
                case APPLIED_AT -> Comparator.comparing(ApplicationViewResponse::appliedAt)
                        .thenComparing(ApplicationViewResponse::applicationId);
                case NAME -> Comparator.comparing((ApplicationViewResponse v) -> v.candidate().name().toLowerCase(Locale.ROOT))
                        .thenComparing(ApplicationViewResponse::applicationId);
            };
            filtered.sort(comparator);

            int total = filtered.size();
            int from = Math.min(criteria.offset(), total);
            int to = Math.min(from + criteria.limit(), total);
            return new ApplicationSearchResponse(
                    criteria.jobId(),
                    total,
                    criteria.limit(),
                    criteria.offset(),
                    filtered.subList(from, to)
            );
        }
    }

    private static final class InMemoryLeaderboardStub implements LeaderboardRepository {
        private final Map<String, Integer> ranks = new HashMap<>();

        void setRank(long jobId, String appId, int rank) {
            ranks.put(jobId + ":" + appId, rank);
        }

        @Override
        public void recordScoredApplication(RankedApplicationRecord record) {}

        @Override
        public LeaderboardResponse queryLeaderboard(LeaderboardQuery query) {
            return null;
        }

        @Override
        public Optional<Integer> getLiveRank(long jobId, String applicationId) {
            return Optional.ofNullable(ranks.get(jobId + ":" + applicationId));
        }

        @Override
        public void saveJobMetadata(JobProjectionMetadata metadata) {}

        @Override
        public void rebuildLeaderboard(JobProjectionMetadata metadata, List<RankedApplicationRecord> records) {}

        @Override
        public void deleteJobLeaderboard(long jobId) {}

        @Override
        public boolean jobExists(long jobId) {
            return true;
        }
    }
}
