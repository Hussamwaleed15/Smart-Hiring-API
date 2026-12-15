package com.smarthiring.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitFilterTests {
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ClientIpResolver ipResolver = new ClientIpResolver();

    private static RateLimiter inMemoryLimiter(int limit) {
        Map<String, AtomicLong> counters = new ConcurrentHashMap<>();
        return clientIp -> {
            long count = counters.computeIfAbsent(clientIp, ignored -> new AtomicLong()).incrementAndGet();
            if (count <= limit) {
                return RateLimitDecision.allow(count, limit);
            }
            return RateLimitDecision.reject(count, limit, 1L);
        };
    }

    @Test
    void enforcesLimitOnRoutesSixAndSevenAndReturnsRetryAfter() throws Exception {
        var filter = new RateLimitFilter(true, inMemoryLimiter(20), ipResolver, objectMapper);

        for (int i = 1; i <= 20; i++) {
            String path = (i % 2 == 0)
                    ? "/api/v1/jobs/2001/applications/upload"
                    : "/api/v1/jobs/2001/applications";
            var request = new MockHttpServletRequest("POST", path);
            request.setRemoteAddr("10.0.0.5");
            var response = new MockHttpServletResponse();
            var chain = new MockFilterChain();

            filter.doFilter(request, response, chain);

            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(chain.getRequest()).isNotNull();
        }

        var blockedRequest = new MockHttpServletRequest("POST", "/api/v1/jobs/2001/applications");
        blockedRequest.setRemoteAddr("10.0.0.5");
        var blockedResponse = new MockHttpServletResponse();
        var blockedChain = new MockFilterChain();

        filter.doFilter(blockedRequest, blockedResponse, blockedChain);

        assertThat(blockedResponse.getStatus()).isEqualTo(429);
        assertThat(blockedResponse.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
        assertThat(blockedChain.getRequest()).isNull();
        var body = objectMapper.readTree(blockedResponse.getContentAsString());
        assertThat(body.get("status").asText()).isEqualTo("error");
        assertThat(body.get("code").asText()).isEqualTo("RATE_LIMITED");
    }

    @Test
    void exemptsBatchRouteEightFromRateLimiting() throws Exception {
        var filter = new RateLimitFilter(true, inMemoryLimiter(2), ipResolver, objectMapper);

        for (int i = 1; i <= 10; i++) {
            var request = new MockHttpServletRequest("POST", "/api/v1/jobs/2001/applications/batch");
            request.setRemoteAddr("10.0.0.9");
            var response = new MockHttpServletResponse();
            var chain = new MockFilterChain();

            filter.doFilter(request, response, chain);

            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(chain.getRequest()).isNotNull();
        }
    }

    @Test
    void tracksRateLimitsIndependentlyPerForwardedClientIp() throws Exception {
        var filter = new RateLimitFilter(true, inMemoryLimiter(1), ipResolver, objectMapper);

        var firstIpReq1 = new MockHttpServletRequest("POST", "/api/v1/jobs/2001/applications");
        firstIpReq1.addHeader("X-Forwarded-For", "192.168.1.10, 10.0.0.1");
        var firstIpRes1 = new MockHttpServletResponse();
        filter.doFilter(firstIpReq1, firstIpRes1, new MockFilterChain());
        assertThat(firstIpRes1.getStatus()).isEqualTo(200);

        var firstIpReq2 = new MockHttpServletRequest("POST", "/api/v1/jobs/2001/applications");
        firstIpReq2.addHeader("X-Forwarded-For", "192.168.1.10, 10.0.0.1");
        var firstIpRes2 = new MockHttpServletResponse();
        filter.doFilter(firstIpReq2, firstIpRes2, new MockFilterChain());
        assertThat(firstIpRes2.getStatus()).isEqualTo(429);

        var secondIpReq = new MockHttpServletRequest("POST", "/api/v1/jobs/2001/applications");
        secondIpReq.addHeader("X-Forwarded-For", "192.168.1.20");
        var secondIpRes = new MockHttpServletResponse();
        filter.doFilter(secondIpReq, secondIpRes, new MockFilterChain());
        assertThat(secondIpRes.getStatus()).isEqualTo(200);
    }

    @Test
    void returnsServiceUnavailableWhenRedisFails() throws Exception {
        RateLimiter failingLimiter = ip -> {
            throw new DataAccessResourceFailureException("redis down");
        };
        var filter = new RateLimitFilter(true, failingLimiter, ipResolver, objectMapper);
        var request = new MockHttpServletRequest("POST", "/api/v1/jobs/2001/applications");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(chain.getRequest()).isNull();
        var body = objectMapper.readTree(response.getContentAsString());
        assertThat(body.get("code").asText()).isEqualTo("UNAVAILABLE");
    }
}
