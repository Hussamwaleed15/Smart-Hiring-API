package com.smarthiring.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class ApiKeyAuthenticationFilterTests {
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ClientIpResolver ipResolver = new ClientIpResolver();

    @Test
    void allowsRecruiterRoutesWhenAuthIsDisabled() throws Exception {
        var filter = new ApiKeyAuthenticationFilter(
                new ApiKeyAuthenticator(false, "secret-key"),
                ipResolver,
                objectMapper
        );
        var request = new MockHttpServletRequest("POST", "/api/v1/jobs");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void rejectsMissingOrWrongKeyOnRecruiterRoutesWhenAuthIsEnabled() throws Exception {
        var filter = new ApiKeyAuthenticationFilter(
                new ApiKeyAuthenticator(true, "top-secret-key"),
                ipResolver,
                objectMapper
        );
        var request = new MockHttpServletRequest("GET", "/api/v1/jobs/2001/leaderboard");
        request.addHeader("X-API-Key", "wrong-key");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(chain.getRequest()).isNull();
        var body = objectMapper.readTree(response.getContentAsString());
        assertThat(body.get("status").asText()).isEqualTo("error");
        assertThat(body.get("code").asText()).isEqualTo("UNAUTHORIZED");
        assertThat(body.get("message").asText()).isNotBlank();
    }

    @Test
    void allowsValidApiKeyOnRecruiterRoutes() throws Exception {
        var filter = new ApiKeyAuthenticationFilter(
                new ApiKeyAuthenticator(true, "top-secret-key"),
                ipResolver,
                objectMapper
        );
        var request = new MockHttpServletRequest("POST", "/api/v1/jobs");
        request.addHeader("X-API-Key", "top-secret-key");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void allowsCandidateRoutesWithoutKeyEvenWhenAuthIsEnabled() throws Exception {
        var filter = new ApiKeyAuthenticationFilter(
                new ApiKeyAuthenticator(true, "top-secret-key"),
                ipResolver,
                objectMapper
        );
        for (String path : new String[]{
                "/api/v1/jobs/2001/applications",
                "/api/v1/jobs/2001/applications/upload",
                "/api/v1/jobs/2001/applications/batch"
        }) {
            var request = new MockHttpServletRequest("POST", path);
            var response = new MockHttpServletResponse();
            var chain = new MockFilterChain();

            filter.doFilter(request, response, chain);

            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(chain.getRequest()).isNotNull();
        }
    }

    @Test
    void failsClosedWhenAuthIsEnabledWithBlankConfiguredKey() throws Exception {
        var filter = new ApiKeyAuthenticationFilter(
                new ApiKeyAuthenticator(true, "   "),
                ipResolver,
                objectMapper
        );
        var request = new MockHttpServletRequest("GET", "/api/v1/jobs");
        request.addHeader("X-API-Key", "anything");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void redactsKeysWithoutLeakingSecretText() {
        assertThat(ApiKeyAuthenticator.redact(null)).isEqualTo("<missing>");
        assertThat(ApiKeyAuthenticator.redact("super-secret-value"))
                .doesNotContain("super")
                .doesNotContain("secret")
                .startsWith("<redacted:");
    }
}
