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
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public final class ApiKeyAuthenticationFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(ApiKeyAuthenticationFilter.class);

    private final ApiKeyAuthenticator authenticator;
    private final ClientIpResolver clientIpResolver;
    private final ObjectMapper objectMapper;

    public ApiKeyAuthenticationFilter(
            ApiKeyAuthenticator authenticator,
            ClientIpResolver clientIpResolver,
            ObjectMapper objectMapper
    ) {
        this.authenticator = authenticator;
        this.clientIpResolver = clientIpResolver;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!authenticator.isEnabled()
                || !SecurityRouteMatcher.requiresApiKey(request.getMethod(), request.getRequestURI())) {
            filterChain.doFilter(request, response);
            return;
        }

        String providedKey = request.getHeader(ApiKeyAuthenticator.API_KEY_HEADER);
        if (authenticator.isAuthorized(providedKey)) {
            filterChain.doFilter(request, response);
            return;
        }

        log.warn(
                "Unauthorized request rejected method={} path={} ip={} key={}",
                request.getMethod(),
                request.getRequestURI(),
                clientIpResolver.resolve(request),
                ApiKeyAuthenticator.redact(providedKey)
        );
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(
                response.getWriter(),
                SecurityErrorResponse.of("UNAUTHORIZED", "missing or invalid API key")
        );
    }
}
