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

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("integration")
class UpdateJobPostgresIntegrationTests {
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
    void updatesMetadataWithoutBumpAndScoringFieldsWithVersionBump() throws Exception {
        var mapper = new ObjectMapper();
        var createRepo = new CreateJobRepository(jdbc);
        createRepo.insert(CreateJobRequest.read(mapper.readTree("""
                {"job_id":4001,"title":"Backend","description":"Java APIs","required_skills":[{"name":"java"}]}
                """)));

        List<String> published = new ArrayList<>();
        var service = new UpdateJobService(
                new UpdateJobRepository(jdbc),
                tx,
                (jobId, version) -> published.add(jobId + ":" + version)
        );

        UpdateJobResponse metaRes = service.update(4001L, UpdateJobRequest.read(mapper.readTree("""
                {"title":"Senior Backend","blind_review":true}
                """)));
        assertThat(metaRes.version()).isEqualTo(1);
        assertThat(metaRes.rescoring()).isFalse();
        assertThat(published).isEmpty();

        UpdateJobResponse scoreRes = service.update(4001L, UpdateJobRequest.read(mapper.readTree("""
                {"description":"Java and Kafka APIs"}
                """)));
        assertThat(scoreRes.version()).isEqualTo(2);
        assertThat(scoreRes.rescoring()).isTrue();
        assertThat(published).containsExactly("4001:2");
    }
}
