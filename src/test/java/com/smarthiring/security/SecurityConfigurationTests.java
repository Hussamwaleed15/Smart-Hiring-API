package com.smarthiring.security;

import com.smarthiring.SmartHiringApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityConfigurationTests {

    @Test
    void authIsDisabledByDefaultAndRateLimitDefaultsToTwentyPerSecond() {
        try (var context = new SpringApplicationBuilder(SmartHiringApplication.class)
                .web(WebApplicationType.NONE)
                .run()) {
            var authenticator = context.getBean(ApiKeyAuthenticator.class);
            var rateLimitProperties = context.getBean(RateLimitProperties.class);
            assertThat(authenticator.isEnabled()).isFalse();
            assertThat(authenticator.isAuthorized(null)).isTrue();
            assertThat(rateLimitProperties.isEnabled()).isTrue();
            assertThat(rateLimitProperties.resolvedRequestsPerSecond()).isEqualTo(20);
            assertThat(rateLimitProperties.resolvedWindowSeconds()).isEqualTo(1);
        }
    }

    @Test
    void bindsAuthOneAndApiKeyFromEnvironmentVariables() {
        var environment = new StandardEnvironment();
        var name = StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;
        environment.getPropertySources().replace(
                name,
                new SystemEnvironmentPropertySource(name, Map.of("AUTH", "1", "API_KEY", "prod-key-123"))
        );

        try (var context = new SpringApplicationBuilder(SmartHiringApplication.class)
                .environment(environment)
                .web(WebApplicationType.NONE)
                .run()) {
            var authenticator = context.getBean(ApiKeyAuthenticator.class);
            assertThat(authenticator.isEnabled()).isTrue();
            assertThat(authenticator.isAuthorized("prod-key-123")).isTrue();
            assertThat(authenticator.isAuthorized("wrong")).isFalse();
        }
    }
}
