package com.smarthiring.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityRouteMatcherTests {

    @Test
    void exemptsRoutesSixSevenAndEightFromApiKeyAuth() {
        assertThat(SecurityRouteMatcher.requiresApiKey("POST", "/api/v1/jobs/2001/applications")).isFalse();
        assertThat(SecurityRouteMatcher.requiresApiKey("POST", "/api/v1/jobs/2001/applications/upload")).isFalse();
        assertThat(SecurityRouteMatcher.requiresApiKey("POST", "/api/v1/jobs/2001/applications/batch")).isFalse();
        assertThat(SecurityRouteMatcher.requiresApiKey("OPTIONS", "/api/v1/jobs")).isFalse();
        assertThat(SecurityRouteMatcher.requiresApiKey("GET", "/dashboard/2001")).isFalse();
    }

    @Test
    void requiresApiKeyOnAllRecruiterAndSystemApiRoutes() {
        assertThat(SecurityRouteMatcher.requiresApiKey("POST", "/api/v1/jobs")).isTrue();
        assertThat(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/jobs")).isTrue();
        assertThat(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/jobs/2001")).isTrue();
        assertThat(SecurityRouteMatcher.requiresApiKey("PATCH", "/api/v1/jobs/2001")).isTrue();
        assertThat(SecurityRouteMatcher.requiresApiKey("POST", "/api/v1/jobs/2001/close")).isTrue();
        assertThat(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/applications/run1-2001-000001")).isTrue();
        assertThat(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/jobs/2001/applications")).isTrue();
        assertThat(SecurityRouteMatcher.requiresApiKey("PATCH", "/api/v1/applications/run1-2001-000001/decision")).isTrue();
        assertThat(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/jobs/2001/leaderboard")).isTrue();
        assertThat(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/jobs/2001/changes")).isTrue();
        assertThat(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/jobs/2001/stream")).isTrue();
        assertThat(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/jobs/2001/stats")).isTrue();
        assertThat(SecurityRouteMatcher.requiresApiKey("POST", "/api/v1/jobs/2001/rescore")).isTrue();
        assertThat(SecurityRouteMatcher.requiresApiKey("DELETE", "/api/v1/jobs/2001")).isTrue();
        assertThat(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/health")).isTrue();
        assertThat(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/stats")).isTrue();
    }

    @Test
    void rateLimitsOnlyRoutesSixAndSevenAndExemptsBatchRouteEight() {
        assertThat(SecurityRouteMatcher.isRateLimited("POST", "/api/v1/jobs/2001/applications")).isTrue();
        assertThat(SecurityRouteMatcher.isRateLimited("POST", "/api/v1/jobs/2001/applications/upload")).isTrue();
        assertThat(SecurityRouteMatcher.isRateLimited("POST", "/api/v1/jobs/2001/applications/batch")).isFalse();
        assertThat(SecurityRouteMatcher.isRateLimited("GET", "/api/v1/jobs/2001/applications")).isFalse();
        assertThat(SecurityRouteMatcher.isRateLimited("POST", "/api/v1/jobs")).isFalse();
    }
}
