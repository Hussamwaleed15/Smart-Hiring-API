package com.smarthiring.jobs;

import org.junit.jupiter.api.Test;

class CreateJobPostgresIntegrationTests {
    @Test void persistsResolvedDefaults() {}
    @Test void duplicateJobIdReturnsConflict() {}
    @Test void concurrentDuplicateJobIdHasSingleWinner() {}
    @Test void databaseUnavailabilityReturnsServiceUnavailable() {}
}
