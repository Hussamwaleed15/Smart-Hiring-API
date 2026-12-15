package com.smarthiring.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "smart-hiring.rate-limit")
public record RateLimitProperties(
        Boolean enabled,
        Integer requestsPerSecond,
        Integer windowSeconds
) {
    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    public int resolvedRequestsPerSecond() {
        return requestsPerSecond == null || requestsPerSecond <= 0 ? 20 : requestsPerSecond;
    }

    public int resolvedWindowSeconds() {
        return windowSeconds == null || windowSeconds <= 0 ? 1 : windowSeconds;
    }
}
