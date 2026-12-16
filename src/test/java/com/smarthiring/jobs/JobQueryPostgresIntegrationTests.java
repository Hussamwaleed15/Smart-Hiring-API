package com.smarthiring.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("integration")
class JobQueryPostgresIntegrationTests {
    private static PostgreSQLContainer<?> postgres;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void startPostgres() {
        postgres = new PostgreSQLContainer<>("postgres:17-alpine");
        postgres.start();

        var dataSource = new DriverManagerDataSource(
                postgres.getJdbcUrl(),
                postgres.getUsername(),
                postgres.getPassword()
        );
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load()
                .migrate();
        jdbc = new JdbcTemplate(dataSource);
    }

    @AfterAll
    static void stopPostgres() {
        if (postgres != null) {
            postgres.stop();
        }
    }

    @Test
    void listsFiltersAndReadsJobsSortedByJobId() throws Exception {
        var mapper = new ObjectMapper();
        var createRepo = new CreateJobRepository(jdbc);
        var queryRepo = new JobQueryRepository(jdbc);

        var job2 = CreateJobRequest.read(mapper.readTree("""
                {"job_id":3002,"title":"Data Engineer","description":"Build ETL","required_skills":[{"name":"sql"}]}
                """));
        var job1 = CreateJobRequest.read(mapper.readTree("""
                {"job_id":3001,"title":"Backend Engineer","description":"Build APIs","required_skills":[{"name":"java"}]}
                """));
        createRepo.insert(job2);
        createRepo.insert(job1);
        jdbc.update("UPDATE jobs SET status = 'CLOSED' WHERE job_id = 3002");

        assertThat(queryRepo.countByStatus("ALL")).isEqualTo(2L);
        assertThat(queryRepo.countByStatus("OPEN")).isEqualTo(1L);
        assertThat(queryRepo.countByStatus("CLOSED")).isEqualTo(1L);

        List<JobViewResponse> all = queryRepo.listByStatus("ALL", 10, 0);
        assertThat(all).extracting(JobViewResponse::jobId).containsExactly(3001L, 3002L);
        assertThat(queryRepo.findById(3001L)).isPresent();
        assertThat(queryRepo.findById(99999L)).isEmpty();
    }
}
