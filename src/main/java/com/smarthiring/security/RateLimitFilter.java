package com.smarthiring.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public final class RateLimitFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private final boolean enabled;
    private final RateLimiter rateLimiter;
    private final ClientIpResolver clientIpResolver;
    private final ObjectMapper objectMapper;

    public RateLimitFilter(
            boolean enabled,
            RateLimiter rateLimiter,
            ClientIpResolver clientIpResolver,
            ObjectMapper objectMapper
    ) {
        this.enabled = enabled;
        this.rateLimiter = rateLimiter;
        this.clientIpResolver = clientIpResolver;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!enabled || !SecurityRouteMatcher.isRateLimited(request.getMethod(), request.getRequestURI())) {
            filterChain.doFilter(request, response);
            return;
        }

        String clientIp = clientIpResolver.resolve(request);
        RateLimitDecision decision;
        try {
            decision = rateLimiter.tryAcquire(clientIp);
        } catch (DataAccessException ex) {
            log.error("Rate limiter unavailable method={} path={} ip={}", request.getMethod(), request.getRequestURI(), clientIp);
            writeError(response, HttpStatus.SERVICE_UNAVAILABLE, "UNAVAILABLE", "rate limiter unavailable");
            return;
        }

        if (decision.allowed()) {
            filterChain.doFilter(request, response);
            return;
        }

        log.warn(
                "Rate limit exceeded method={} path={} ip={} count={} limit={}",
                request.getMethod(),
                request.getRequestURI(),
                clientIp,
                decision.currentCount(),
                decision.limit()
        );
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(decision.retryAfterSeconds()));
        writeError(response, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "rate limit exceeded");
    }

    private void writeError(
            HttpServletResponse response,
            HttpStatus status,
            String code,
            String message
    ) throws IOException {
        response.setStatus(status.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), SecurityErrorResponse.of(code, message));
    }
}
