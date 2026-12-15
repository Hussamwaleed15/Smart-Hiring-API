package com.smarthiring.system;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public final class RequestMetricsFilter extends OncePerRequestFilter {
    private final SystemMetricsRegistry metricsRegistry;

    public RequestMetricsFilter(SystemMetricsRegistry metricsRegistry) {
        this.metricsRegistry = metricsRegistry;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String path = request.getRequestURI();
        if (path != null && (path.equals("/api/v1") || path.startsWith("/api/v1/"))) {
            metricsRegistry.recordRequest();
        }
        filterChain.doFilter(request, response);
    }
}
