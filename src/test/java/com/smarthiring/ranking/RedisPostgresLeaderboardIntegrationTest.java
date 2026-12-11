package com.smarthiring.ranking;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class RedisPostgresLeaderboardIntegrationTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
            .withDatabaseName("smart_hiring")
            .withUsername("smart_hiring")
            .withPassword("smart_hiring");

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redisTemplate;
    private static JdbcTemplate jdbcTemplate;
    private static ObjectMapper objectMapper;
    private static RedisLeaderboardRepository repository;
    private static LeaderboardRebuildService rebuildService;

    @BeforeAll
    static void setupInfrastructure() {
        connectionFactory = new LettuceConnectionFactory(REDIS.getHost(), REDIS.getMappedPort(6379));
        connectionFactory.afterPropertiesSet();
        redisTemplate = new StringRedisTemplate(connectionFactory);
        redisTemplate.afterPropertiesSet();

        objectMapper = new RankingConfiguration().rankingObjectMapper();
        repository = new RedisLeaderboardRepository(redisTemplate, objectMapper);

        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        );
        jdbcTemplate = new JdbcTemplate(dataSource);
        rebuildService = new LeaderboardRebuildService(jdbcTemplate, repository, objectMapper);

        jdbcTemplate.execute("""
                CREATE TABLE jobs (
                    job_id BIGINT PRIMARY KEY,
                    title VARCHAR(200) NOT NULL,
                    description TEXT NOT NULL,
                    location VARCHAR(120),
                    remote BOOLEAN NOT NULL DEFAULT FALSE,
                    requirements JSONB NOT NULL,
                    weights JSONB NOT NULL,
                    top_n SMALLINT NOT NULL DEFAULT 10,
                    blind_review BOOLEAN NOT NULL DEFAULT FALSE,
                    status VARCHAR(10) NOT NULL DEFAULT 'OPEN',
                    version INTEGER NOT NULL DEFAULT 1,
                    change_seq BIGINT NOT NULL DEFAULT 0,
                    closes_at TIMESTAMPTZ,
                    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
                );
                CREATE TABLE applications (
                    application_id VARCHAR(64) PRIMARY KEY,
                    job_id BIGINT NOT NULL REFERENCES jobs(job_id) ON DELETE CASCADE,
                    name VARCHAR(120) NOT NULL,
                    email VARCHAR(254) NOT NULL,
                    phone VARCHAR(40),
                    location VARCHAR(120),
                    cv_text TEXT NOT NULL,
                    cv_sha256 CHAR(64) NOT NULL,
                    skills TEXT[] NOT NULL DEFAULT ARRAY[]::TEXT[],
                    years_experience NUMERIC(4,1) NOT NULL DEFAULT 0,
                    education VARCHAR(12) NOT NULL DEFAULT 'NONE',
                    processing_status VARCHAR(8) NOT NULL DEFAULT 'QUEUED',
                    score NUMERIC(5,2),
                    breakdown JSONB,
                    matched_skills TEXT[],
                    missing_skills TEXT[],
                    knocked_out BOOLEAN NOT NULL DEFAULT FALSE,
                    decision VARCHAR(12) NOT NULL DEFAULT 'NEW',
                    decision_note TEXT,
                    job_version INTEGER NOT NULL,
                    scored_version INTEGER,
                    applied_at TIMESTAMPTZ NOT NULL,
                    scored_at TIMESTAMPTZ
                );
                CREATE TABLE job_changes (
                    job_id BIGINT NOT NULL,
                    seq BIGINT NOT NULL,
                    type VARCHAR(24) NOT NULL,
                    payload JSONB NOT NULL,
                    ts TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (job_id, seq)
                );
                """);
    }

    @BeforeEach
    void cleanState() {
        redisTemplate.getConnectionFactory().getConnection().serverCommands().flushAll();
        jdbcTemplate.execute("TRUNCATE TABLE job_changes, applications, jobs CASCADE");
    }

    @Test
    void enforcesExactTieBreakingAndRescoreTransitionInRedis() {
        long jobId = 2001L;
        repository.saveJobMetadata(new JobProjectionMetadata(jobId, 1, 5L, false, 6, 6, 1));

        Instant t1 = Instant.parse("2026-12-10T10:00:00.100000Z");
        Instant t2 = Instant.parse("2026-12-10T10:00:00.200000Z");

        repository.recordScoredApplication(app("app-late", jobId, "Late", "90.00", t2, Decision.NEW, false, Set.of("python")));
        repository.recordScoredApplication(app("app-z", jobId, "Zed", "90.00", t1, Decision.NEW, false, Set.of("python")));
        repository.recordScoredApplication(app("app-a", jobId, "Ali", "90.00", t1, Decision.NEW, false, Set.of("python")));
        repository.recordScoredApplication(app("app-top", jobId, "Top", "95.50", t2, Decision.NEW, false, Set.of("python")));
        repository.recordScoredApplication(app("app-ko", jobId, "KO", "99.00", t1, Decision.NEW, true, Set.of("python")));

        LeaderboardResponse response = repository.queryLeaderboard(LeaderboardQuery.defaults(jobId));
        assertEquals(4L, response.totalRanked());
        assertEquals(
                List.of("app-top", "app-a", "app-z", "app-late"),
                response.entries().stream().map(LeaderboardEntry::applicationId).toList()
        );
        assertEquals(List.of(1, 2, 3, 4), response.entries().stream().map(LeaderboardEntry::rank).toList());
        assertEquals(Optional.of(2), repository.getLiveRank(jobId, "app-a"));
        assertEquals(Optional.empty(), repository.getLiveRank(jobId, "app-ko"));

        // Re-score app-late to 98.00 and verify no stale ZSET entry remains
        repository.recordScoredApplication(app("app-late", jobId, "Late", "98.00", t2, Decision.SHORTLISTED, false, Set.of("python")));
        LeaderboardResponse afterRescore = repository.queryLeaderboard(LeaderboardQuery.defaults(jobId));
        assertEquals(4L, afterRescore.totalRanked());
        assertEquals(
                List.of("app-late", "app-top", "app-a", "app-z"),
                afterRescore.entries().stream().map(LeaderboardEntry::applicationId).toList()
        );
        assertEquals(Optional.of(1), repository.getLiveRank(jobId, "app-late"));
    }

    @Test
    void supportsPaginationFiltersKnockedOutBreakdownAndBlindReview() {
        long jobId = 2002L;
        repository.saveJobMetadata(new JobProjectionMetadata(jobId, 2, 12L, true, 5, 5, 1));

        Instant base = Instant.parse("2026-12-10T10:00:00Z");
        repository.recordScoredApplication(app("a1", jobId, "Sara Ali", "95.00", base, Decision.SHORTLISTED, false, Set.of("js", "k8s")));
        repository.recordScoredApplication(app("a2", jobId, "Omar", "90.00", base, Decision.REJECTED, false, Set.of("javascript", "kubernetes")));
        repository.recordScoredApplication(app("a3", jobId, "Lina", "85.00", base, Decision.SHORTLISTED, false, Set.of("javascript")));
        repository.recordScoredApplication(app("a4", jobId, "Mona", "70.00", base, Decision.SHORTLISTED, false, Set.of("javascript", "kubernetes")));
        repository.recordScoredApplication(app("a5", jobId, "Karim", "99.00", base, Decision.SHORTLISTED, true, Set.of("javascript", "kubernetes")));

        // Pagination stability
        LeaderboardResponse page1 = repository.queryLeaderboard(LeaderboardQuery.builder(jobId).limit(2).offset(0).build());
        LeaderboardResponse page2 = repository.queryLeaderboard(LeaderboardQuery.builder(jobId).limit(2).offset(2).build());
        LeaderboardResponse page3 = repository.queryLeaderboard(LeaderboardQuery.builder(jobId).limit(2).offset(4).build());

        assertEquals(List.of("a1", "a2"), page1.entries().stream().map(LeaderboardEntry::applicationId).toList());
        assertEquals(List.of("a3", "a4"), page2.entries().stream().map(LeaderboardEntry::applicationId).toList());
        assertTrue(page3.entries().isEmpty());

        // Blind review masks candidate names
        assertEquals("Candidate a1", page1.entries().get(0).name());

        // Combined filters: skill=js&skill=k8s, decision=shortlisted, min_score=70, include_knocked_out=true, include=breakdown
        LeaderboardResponse filtered = repository.queryLeaderboard(
                LeaderboardQuery.builder(jobId)
                        .decisionParam("shortlisted")
                        .skills(List.of("js", "k8s"))
                        .minScore(70)
                        .includeKnockedOut(true)
                        .includeBreakdown(true)
                        .build()
        );

        assertEquals(3, filtered.entries().size());
        assertEquals(List.of("a1", "a4", "a5"), filtered.entries().stream().map(LeaderboardEntry::applicationId).toList());
        assertEquals(1, filtered.entries().get(0).rank());
        assertEquals(4, filtered.entries().get(1).rank());
        assertNull(filtered.entries().get(2).rank());
        assertNotNull(filtered.entries().get(0).breakdown());

        // Negative boundary: missing job throws JobNotFoundException
        assertThrows(JobNotFoundException.class, () -> repository.queryLeaderboard(LeaderboardQuery.defaults(999999L)));
    }

    @Test
    void rebuildsIdenticalLeaderboardFromPostgresAfterRedisRestartAndFlush() {
        long jobId = 2003L;
        jdbcTemplate.update("""
                INSERT INTO jobs (job_id, title, description, requirements, weights, blind_review, version)
                VALUES (?, 'Backend Engineer', 'Kafka Redis', '{}'::jsonb, '{}'::jsonb, false, 3)
                """, jobId);
        jdbcTemplate.update("""
                INSERT INTO job_changes (job_id, seq, type, payload)
                VALUES (?, 15, 'JOB_UPDATED', '{"version":3}'::jsonb)
                """, jobId);

        insertDbApp("id-1", jobId, "Nour", "96.00", "2026-12-10T09:00:00.000100Z", "SCORED", false, "SHORTLISTED", 3, new String[]{"python", "kafka"});
        insertDbApp("id-2", jobId, "Tarek", "96.00", "2026-12-10T09:00:00.000200Z", "SCORED", false, "NEW", 3, new String[]{"python"});
        insertDbApp("id-3", jobId, "Heba", "96.00", "2026-12-10T09:00:00.000200Z", "SCORED", false, "NEW", 3, new String[]{"python"});
        insertDbApp("id-ko", jobId, "KO User", "99.00", "2026-12-10T09:00:00Z", "SCORED", true, "NEW", 3, new String[]{"kafka"});
        insertDbApp("id-queued", jobId, "Queued User", null, "2026-12-10T09:00:00Z", "QUEUED", false, "NEW", 3, new String[]{"python"});

        rebuildService.rebuildJob(jobId);
        LeaderboardResponse beforeFlush = repository.queryLeaderboard(
                LeaderboardQuery.builder(jobId).includeKnockedOut(true).includeBreakdown(true).build()
        );

        // Simulate Redis container loss / flush
        redisTemplate.getConnectionFactory().getConnection().serverCommands().flushAll();
        assertFalse(repository.jobExists(jobId));

        // Rebuild from durable PostgreSQL records
        rebuildService.rebuildAllJobs();
        LeaderboardResponse afterRebuild = repository.queryLeaderboard(
                LeaderboardQuery.builder(jobId).includeKnockedOut(true).includeBreakdown(true).build()
        );

        assertEquals(beforeFlush.jobVersion(), afterRebuild.jobVersion());
        assertEquals(beforeFlush.changeSeq(), afterRebuild.changeSeq());
        assertEquals(beforeFlush.totalReceived(), afterRebuild.totalReceived());
        assertEquals(beforeFlush.totalScored(), afterRebuild.totalScored());
        assertEquals(beforeFlush.totalRanked(), afterRebuild.totalRanked());
        assertEquals(beforeFlush.entries(), afterRebuild.entries());
        assertEquals(5L, afterRebuild.totalReceived());
        assertEquals(4L, afterRebuild.totalScored());
        assertEquals(3L, afterRebuild.totalRanked());
        assertEquals(List.of("id-1", "id-2", "id-3", "id-ko"),
                afterRebuild.entries().stream().map(LeaderboardEntry::applicationId).toList());
    }

    @Test
    void ordersFiftyThousandCandidatesExactlyIncludingDenseTies() {
        long jobId = 50000L;
        int total = 50_000;
        List<RankedApplicationRecord> records = new ArrayList<>(total);
        Random random = new Random(42L);
        Instant base = Instant.parse("2026-12-10T10:00:00Z");

        for (int i = 0; i < total; i++) {
            // Deliberately create dense score ties (only 200 distinct scores across 50k rows)
            // and dense timestamp ties (only 500 distinct sub-second instants)
            BigDecimal score = BigDecimal.valueOf(random.nextInt(200) * 50, 2); // 0.00 .. 99.50 step 0.50
            Instant appliedAt = base.plusNanos((random.nextInt(500)) * 1_000L);
            String appId = String.format("run50k-%06d", i);
            records.add(new RankedApplicationRecord(
                    appId, jobId, "Candidate " + i, score, appliedAt,
                    Decision.NEW, 1, false, Set.of("java"), null, List.of(), List.of()
            ));
        }

        JobProjectionMetadata metadata = new JobProjectionMetadata(jobId, 1, total, false, total, total, 0);
        repository.rebuildLeaderboard(metadata, records);

        List<String> expectedIds = records.stream()
                .sorted(LeaderboardOrdering.COMPARATOR)
                .map(RankedApplicationRecord::applicationId)
                .toList();

        long startNs = System.nanoTime();
        LeaderboardResponse top20 = repository.queryLeaderboard(LeaderboardQuery.builder(jobId).limit(20).offset(0).build());
        long queryMs = (System.nanoTime() - startNs) / 1_000_000;

        LeaderboardResponse midPage = repository.queryLeaderboard(LeaderboardQuery.builder(jobId).limit(500).offset(25_000).build());
        LeaderboardResponse tailPage = repository.queryLeaderboard(LeaderboardQuery.builder(jobId).limit(500).offset(49_500).build());

        assertEquals(total, top20.totalRanked());
        assertEquals(expectedIds.subList(0, 20), top20.entries().stream().map(LeaderboardEntry::applicationId).toList());
        assertEquals(expectedIds.subList(25_000, 25_500), midPage.entries().stream().map(LeaderboardEntry::applicationId).toList());
        assertEquals(expectedIds.subList(49_500, 50_000), tailPage.entries().stream().map(LeaderboardEntry::applicationId).toList());
        assertTrue(queryMs < 1_000, "Hot-path top 20 query should be sub-second even on cold local container, took " + queryMs + "ms");
    }

    private void insertDbApp(
            String appId,
            long jobId,
            String name,
            String score,
            String appliedAt,
            String status,
            boolean knockedOut,
            String decision,
            int version,
            String[] skills
    ) {
        jdbcTemplate.update(con -> {
            var ps = con.prepareStatement("""
                    INSERT INTO applications (
                        application_id, job_id, name, email, cv_text, cv_sha256,
                        skills, processing_status, score, breakdown, matched_skills, missing_skills,
                        knocked_out, decision, job_version, scored_version, applied_at, scored_at
                    ) VALUES (?, ?, ?, ?, 'cv', ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?, ?, ?, ?)
                    """);
            ps.setString(1, appId);
            ps.setLong(2, jobId);
            ps.setString(3, name);
            ps.setString(4, appId + "@example.com");
            ps.setString(5, "0".repeat(64));
            ps.setArray(6, con.createArrayOf("text", skills));
            ps.setString(7, status);
            if (score == null) {
                ps.setNull(8, java.sql.Types.NUMERIC);
                ps.setNull(9, java.sql.Types.VARCHAR);
                ps.setNull(10, java.sql.Types.ARRAY);
                ps.setNull(11, java.sql.Types.ARRAY);
                ps.setNull(15, java.sql.Types.INTEGER);
                ps.setNull(17, java.sql.Types.TIMESTAMP_WITH_TIMEZONE);
            } else {
                ps.setBigDecimal(8, new BigDecimal(score));
                ps.setString(9, "{\"skills\":0.8,\"experience\":1.0,\"education\":1.0,\"text_similarity\":0.0}");
                ps.setArray(10, con.createArrayOf("text", skills));
                ps.setArray(11, con.createArrayOf("text", new String[]{}));
                ps.setInt(15, version);
                ps.setTimestamp(17, java.sql.Timestamp.from(Instant.parse(appliedAt)));
            }
            ps.setBoolean(12, knockedOut);
            ps.setString(13, decision);
            ps.setInt(14, version);
            ps.setTimestamp(16, java.sql.Timestamp.from(Instant.parse(appliedAt)));
            return ps;
        });
    }

    private static RankedApplicationRecord app(
            String id,
            long jobId,
            String name,
            String score,
            Instant appliedAt,
            Decision decision,
            boolean knockedOut,
            Set<String> skills
    ) {
        return new RankedApplicationRecord(
                id, jobId, name, new BigDecimal(score), appliedAt, decision, 1, knockedOut,
                skills, new ScoreBreakdown(0.9, 1.0, 1.0, 0.0), List.copyOf(skills), List.of()
        );
    }
}
