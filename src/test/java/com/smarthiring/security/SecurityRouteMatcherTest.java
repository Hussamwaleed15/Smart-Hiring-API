package com.smarthiring.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SecurityRouteMatcherTest {

    @Test
    void candidateSubmissionRoutesArePublic() {
        assertFalse(SecurityRouteMatcher.requiresApiKey("POST", "/api/v1/jobs/2001/applications"));
        assertFalse(SecurityRouteMatcher.requiresApiKey("POST", "/api/v1/jobs/2001/applications/upload"));
        assertFalse(SecurityRouteMatcher.requiresApiKey("POST", "/api/v1/jobs/2001/applications/batch"));
    }

    @Test
    void recruiterRoutesRequireApiKey() {
        assertTrue(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/jobs"));
        assertTrue(SecurityRouteMatcher.requiresApiKey("PATCH", "/api/v1/applications/a-1/decision"));
        assertTrue(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/jobs/2001/applications"));
        assertTrue(SecurityRouteMatcher.requiresApiKey("POST", "/api/v1/bonus/applications/a-1/status-token"));
        assertTrue(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/bonus/jobs/2001/webhooks"));
    }

    @Test
    void candidateStatusLookupIsPublicOnlyForGetWithWellFormedToken() {
        String token = "AbCdEfGhIjKlMnOpQrStUvWxYz012345";
        assertFalse(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/bonus/candidate-status/" + token));
        assertTrue(SecurityRouteMatcher.requiresApiKey("DELETE", "/api/v1/bonus/candidate-status/" + token));
        assertTrue(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/bonus/candidate-status/short"));
        assertTrue(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/bonus/candidate-status/" + token + "/extra"));
        assertTrue(SecurityRouteMatcher.requiresApiKey("GET", "/api/v1/bonus/candidate-status/../../jobs"));
    }
}
