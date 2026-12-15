package com.smarthiring.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.concurrent.*;

import static com.smarthiring.jobs.CreateJobContractTests.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class CreateJobPostgresIntegrationTests {
    static final PostgreSQLContainer<?> DATABASE = new PostgreSQLContainer<>("postgres:17.7-alpine");

    static {
        DATABASE.start();
        Flyway.configure().dataSource(DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword())
                .load().migrate();
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired CreateJobService service;
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void persistsResolvedDefaults() throws Exception {
        create(mvc, MINIMAL).andExpect(status().isCreated());
        var row = jdbc.queryForMap("SELECT * FROM jobs WHERE job_id = 2001");
        assertThat(row).containsEntry("title", "Developer").containsEntry("description", "Build APIs")
                .containsEntry("status", "OPEN").containsEntry("version", 1)
                .containsEntry("change_seq", 0L).containsEntry("remote", false)
                .containsEntry("blind_review", false).containsEntry("location", null)
                .containsEntry("closes_at", null);
        assertThat(((Number) row.get("top_n")).intValue()).isEqualTo(10);
        assertThat(mapper.readTree(row.get("requirements").toString())).isEqualTo(mapper.readTree("""
                {"required_skills":[{"name":"java","weight":1,"must_have":false}],
                 "nice_to_have_skills":[],"min_years_experience":0,"min_education":"NONE"}
                """));
        var weights = mapper.readTree(row.get("weights").toString());
        assertThat(weights.fieldNames()).toIterable().containsExactlyInAnyOrder("skills", "experience", "education", "text_similarity");
        assertThat(weights.path("skills").asDouble()).isEqualTo(0.5);
        assertThat(weights.path("experience").asDouble()).isEqualTo(0.2);
        assertThat(weights.path("education").asDouble()).isEqualTo(0.1);
        assertThat(weights.path("text_similarity").asDouble()).isEqualTo(0.2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM applications WHERE job_id = 2001", Long.class)).isZero();
    }

    @Test
    void persistsCompleteRequestWithTimezoneLessClosesAt() throws Exception {
        create(mvc, """
                {"job_id":-2004,"title":"Lead","description":"Build services","location":"Cairo","remote":true,
                 "required_skills":[{"name":"JavaScript","weight":5,"must_have":true}],
                 "nice_to_have_skills":["postgres"],"min_years_experience":2.5,"min_education":"PHD",
                 "weights":{"skills":0.7,"experience":0.1,"education":0.2,"text_similarity":0},
                 "top_n":100,"blind_review":true,"closes_at":"2027-03-01T20:00:00"}
                """).andExpect(status().isCreated());
        var row = jdbc.queryForMap("SELECT * FROM jobs WHERE job_id = -2004");
        assertThat(row).containsEntry("location", "Cairo").containsEntry("remote", true).containsEntry("blind_review", true);
        assertThat(((Number) row.get("top_n")).intValue()).isEqualTo(100);
        OffsetDateTime closesAt = jdbc.queryForObject("SELECT closes_at FROM jobs WHERE job_id = -2004",
                (rs, i) -> rs.getObject(1, OffsetDateTime.class));
        assertThat(closesAt).isEqualTo(OffsetDateTime.parse("2027-03-01T20:00:00Z"));
        assertThat(mapper.readTree(row.get("requirements").toString())).isEqualTo(mapper.readTree("""
                {"required_skills":[{"name":"JavaScript","weight":5,"must_have":true}],
                 "nice_to_have_skills":["postgres"],"min_years_experience":2.5,"min_education":"PHD"}
                """));
    }

    @Test
    void duplicateJobIdReturnsConflict() throws Exception {
        String body = MINIMAL.replace("2001", "2002");
        create(mvc, body).andExpect(status().isCreated());
        create(mvc, body.replace("Developer", "Changed")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("JOB_ALREADY_EXISTS"));
        assertThat(jdbc.queryForObject("SELECT title FROM jobs WHERE job_id = 2002", String.class)).isEqualTo("Developer");
    }

    @Test
    void concurrentDuplicateJobIdHasSingleWinner() throws Exception {
        int count = 8;
        var ready = new CountDownLatch(count);
        var start = new CountDownLatch(1);
        var results = new ArrayList<Future<Integer>>();
        try (var executor = Executors.newFixedThreadPool(count)) {
            for (int i = 0; i < count; i++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) throw new TimeoutException("start barrier timed out");
                    var response = create(mvc, MINIMAL.replace("2001", "2003")).andReturn().getResponse();
                    if (response.getStatus() == 409) {
                        assertThat(mapper.readTree(response.getContentAsString()).path("code").asText())
                                .isEqualTo("JOB_ALREADY_EXISTS");
                    }
                    return response.getStatus();
                }));
            }
            boolean allReady = ready.await(10, TimeUnit.SECONDS);
            start.countDown();
            assertThat(allReady).isTrue();
            var statuses = new ArrayList<Integer>();
            for (var result : results) statuses.add(result.get(20, TimeUnit.SECONDS));
            assertThat(statuses).containsExactlyInAnyOrder(201, 409, 409, 409, 409, 409, 409, 409);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM jobs WHERE job_id = 2003", Long.class)).isEqualTo(1L);
    }

    @Test
    void unrelatedConstraintFailureRollsBackAndLeavesIdAvailable() throws Exception {
        var job = CreateJobRequest.read(mapper.readTree(MINIMAL.replace("2001", "2005")));
        var invalid = new CreateJobRequest(job.jobId(), job.title(), "", job.location(), job.remote(),
                job.requirements(), job.weights(), job.topN(), job.blindReview(), job.closesAt());
        assertThatThrownBy(() -> service.create(invalid))
                .isInstanceOfSatisfying(JobRequestException.class,
                        error -> assertThat(error.code).isEqualTo("INTERNAL_ERROR"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM jobs WHERE job_id = 2005", Long.class)).isZero();
        create(mvc, MINIMAL.replace("2001", "2005")).andExpect(status().isCreated());
    }

    @Test
    void rejectsInvalidWeightsWithoutWritingAndPersistsAcceptedWeightsUnnormalized() throws Exception {
        for (String weights : new String[]{
                weights("1.2", "-0.2", "0", "0"), weights("0.9989", "0", "0", "0"),
                weights("1", "0.0011", "0", "0"), "{\"skills\":1}", "null"}) {
            create(mvc, withField("\"weights\":" + weights).replace("2001", "2006"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(content().json("""
                            {"status":"error","code":"INVALID_WEIGHTS","message":"invalid scoring weights"}
                            """, true));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM jobs WHERE job_id = 2006", Long.class)).isZero();
        }
        create(mvc, withField("\"weights\":" + weights("1", "0.001", "0", "0")).replace("2001", "2006"))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("""
                SELECT weights = '{"skills":1,"experience":0.001,"education":0,"text_similarity":0}'::jsonb
                FROM jobs WHERE job_id = 2006
                """, Boolean.class)).isTrue();
        create(mvc, withField("\"weights\":" + weights("0.999", "0", "0", "0")).replace("2001", "2007"))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("""
                SELECT weights = '{"skills":0.999,"experience":0,"education":0,"text_similarity":0}'::jsonb
                FROM jobs WHERE job_id = 2007
                """, Boolean.class)).isTrue();
    }

    @Test
    void databaseUnavailabilityReturnsServiceUnavailable() throws Exception {
        var outage = new PostgreSQLContainer<>("postgres:17.7-alpine");
        String url;
        String username;
        String password;
        try (outage) {
            outage.start();
            url = outage.getJdbcUrl();
            username = outage.getUsername();
            password = outage.getPassword();
        }
        var dataSource = new DriverManagerDataSource(url, username, password);
        var service = new CreateJobService(new CreateJobRepository(new JdbcTemplate(dataSource)),
                new TransactionTemplate(new DataSourceTransactionManager(dataSource)));
        var unavailable = MockMvcBuilders.standaloneSetup(new CreateJobController(service, mapper)).build();
        create(unavailable, MINIMAL).andExpect(status().isServiceUnavailable())
                .andExpect(content().json("""
                        {"status":"error","code":"UNAVAILABLE","message":"database unavailable"}
                        """, true));
    }
}
