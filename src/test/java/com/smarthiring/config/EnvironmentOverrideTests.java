package com.smarthiring.config;

import com.smarthiring.SmartHiringApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EnvironmentOverrideTests {
    @Test
    void environmentVariablesOverrideDefaults() {
        // Fake environment variables, so the real machine is not changed
        var environment = new StandardEnvironment();
        var name = StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;
        environment.getPropertySources().replace(name,
                new SystemEnvironmentPropertySource(name, Map.of("APP_ROLE", "worker", "APP_PORT", "9000")));

        try (var context = new SpringApplicationBuilder(SmartHiringApplication.class)
                .environment(environment)
                .web(WebApplicationType.NONE)
                .run()) {
            var properties = context.getBean(SmartHiringProperties.class);
            assertThat(properties.role()).isEqualTo("worker");
            assertThat(properties.ports().api()).isEqualTo(9000);
        }
    }
}
