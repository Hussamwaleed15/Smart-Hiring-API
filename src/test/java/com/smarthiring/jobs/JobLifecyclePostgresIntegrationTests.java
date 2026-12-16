package com.smarthiring.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("integration")
class JobLifecyclePostgresIntegrationTests {
    private static PostgreSQLContainer<?> postgres;
    private static JdbcTemplate jdbc;
    private static TransactionTemplate tx;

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
        tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }

    @AfterAll
    static void stopPostgres() {
        if (postgres != null) {
            postgres.stop();
        }
    }

    @Test
    void closesIdempotentlyAndDeletesCascadingApplications() throws Exception {
        var mapper = new ObjectMapper();
        new CreateJobRepository(jdbc).insert(CreateJobRequest.read(mapper.readTree("""
                {"job_id":5001,"title":"SRE","description":"Operate Kafka","required_skills":[{"name":"kafka"}]}
                """)));

        jdbc.update("""
                INSERT INTO applications (application_id, job_id, name, email, cv_text, cv_sha256,
                                          job_version, applied_at)
                VALUES ('app-5001-1', 5001, 'Sara', 'sara@example.com', 'Kafka SRE',
                        repeat('a', 64), 1, CURRENT_TIMESTAMP),
                       ('app-5001-2', 5001, 'Omar', 'omar@example.com', 'Linux SRE',
                        repeat('b', 64), 1, CURRENT_TIMESTAMP)
                """);

        JobLifecycleRedisCleaner noopCleaner = new JobLifecycleRedisCleaner() {
            @Override
            public void markClosed(long jobId) {
            }

            @Override
            public void deleteJobData(long jobId, List<String> applicationIds) {
            }
        };
        var service = new JobLifecycleService(new JobLifecycleRepository(jdbc), tx, noopCleaner);

        CloseJobResponse firstClose = service.close(5001L);
        CloseJobResponse secondClose = service.close(5001L);
        assertThat(firstClose.status()).isEqualTo("closed");
        assertThat(secondClose.status()).isEqualTo("closed");
        assertThat(jdbc.queryForObject("SELECT status FROM jobs WHERE job_id = 5001", String.class))
                .isEqualTo("CLOSED");

        DeleteJobResponse deleted = service.delete(5001L);
        assertThat(deleted.status()).isEqualTo("deleted");
        assertThat(deleted.applicationsDeleted()).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM applications WHERE job_id = 5001", Long.class))
                .isEqualTo(0L);
        assertThatThrownBy(() -> service.delete(5001L)).isInstanceOf(JobRequestException.class);
    }
}
