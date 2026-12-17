package com.smarthiring.persistence;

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

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("integration")
class ApplicationPersistencePostgresIntegrationTests {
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
    void upsertsBatchEnforcingVersionMonotonicityAndPersistsJobChanges() {
        jdbc.update("""
                INSERT INTO jobs (job_id, title, description, requirements, weights)
                VALUES (6001, 'Backend', 'Build APIs',
                        CAST('{"required_skills":[{"name":"java","weight":5,"must_have":true}]}' AS jsonb),
                        CAST('{"skills":0.5,"experience":0.2,"education":0.1,"text_similarity":0.2}' AS jsonb))
                """);

        var repo = new ApplicationPersistenceRepository(jdbc);
        var writer = new ApplicationBatchWriter(repo, tx, 50);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        writer.enqueueApplication(ApplicationWriteRecord.queued(
                "app-6001-1", 6001L, "Sara", "sara@example.com", null, "Cairo",
                "Java Spring Boot", List.of("java"), new BigDecimal("5.0"), "MASTER", 1, now
        ));
        writer.flushApplications();

        jdbc.update("UPDATE applications SET decision = 'SHORTLISTED' WHERE application_id = 'app-6001-1'");

        writer.enqueueApplication(ApplicationWriteRecord.scored(
                "app-6001-1", 6001L, "Sara", "sara@example.com", null, "Cairo",
                "Java Spring Boot", List.of("java"), new BigDecimal("5.0"), "MASTER",
                new BigDecimal("94.00"), """
                        {"skills":95,"experience":90,"education":100,"text_similarity":90}
                        """, List.of("java"), List.of(), false, 1, 2, now, now
        ));
        writer.flushApplications();

        writer.enqueueApplication(ApplicationWriteRecord.scored(
                "app-6001-1", 6001L, "Sara", "sara@example.com", null, "Cairo",
                "Java Spring Boot", List.of("java"), new BigDecimal("5.0"), "MASTER",
                new BigDecimal("40.00"), """
                        {"skills":40,"experience":40,"education":40,"text_similarity":40}
                        """, List.of("java"), List.of(), false, 1, 1, now, now
        ));
        writer.flushApplications();

        var row = jdbc.queryForMap(
                "SELECT processing_status, score, scored_version, decision FROM applications WHERE application_id = 'app-6001-1'"
        );
        assertThat(row.get("processing_status")).isEqualTo("SCORED");
        assertThat((BigDecimal) row.get("score")).isEqualByComparingTo("94.00");
        assertThat(row.get("scored_version")).isEqualTo(2);
        assertThat(row.get("decision")).isEqualTo("SHORTLISTED");

        writer.enqueueChange(new JobChangeRecord(6001L, 1L, "TOP_CHANGED", """
                {"application_id":"app-6001-1","rank":1}
                """, now));
        writer.enqueueChange(new JobChangeRecord(6001L, 2L, "DECISION_CHANGED", """
                {"application_id":"app-6001-1","decision":"SHORTLISTED"}
                """, now));
        BatchFlushResult flush = writer.flushAll();

        assertThat(flush.changesWritten()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT change_seq FROM jobs WHERE job_id = 6001", Long.class))
                .isEqualTo(2L);
    }

    @Test
    void applicationsOfADeletedJobAreSkippedWithoutFailingTheBatch() {
        jdbc.update("""
                INSERT INTO jobs (job_id, title, description, requirements, weights)
                VALUES (6002, 'Live job', 'Still open',
                        CAST('{"required_skills":[{"name":"java","weight":5,"must_have":true}]}' AS jsonb),
                        CAST('{"skills":0.5,"experience":0.2,"education":0.1,"text_similarity":0.2}' AS jsonb))
                """);
        var repo = new ApplicationPersistenceRepository(jdbc);
        var writer = new ApplicationBatchWriter(repo, tx, 50);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        // Same flush: one application for an existing job, one for a job that was deleted mid-scoring.
        writer.enqueueApplication(ApplicationWriteRecord.queued(
                "app-6002-live", 6002L, "Live", "live@example.com", null, null,
                "Java", List.of("java"), new BigDecimal("3.0"), "BACHELOR", 1, now));
        writer.enqueueApplication(ApplicationWriteRecord.queued(
                "app-deleted-job", 999_999L, "Gone", "gone@example.com", null, null,
                "Java", List.of("java"), new BigDecimal("3.0"), "BACHELOR", 1, now));
        writer.flushApplications();

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM applications WHERE application_id = 'app-6002-live'", Long.class)).isEqualTo(1L);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM applications WHERE application_id = 'app-deleted-job'", Long.class)).isEqualTo(0L);
    }
}
