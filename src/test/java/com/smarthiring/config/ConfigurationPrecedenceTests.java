package com.smarthiring.config;

import com.smarthiring.SmartHiringApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

class ConfigurationPrecedenceTests {
    @Test
    void profileOverridesDefaultConfiguration() {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(SmartHiringApplication.class)
                .web(WebApplicationType.NONE)
                .profiles("test")
                .run()) {
            SmartHiringProperties properties = context.getBean(SmartHiringProperties.class);
            assertThat(properties.role()).isEqualTo("test");
            assertThat(properties.ports().api()).isEqualTo(18000);
        }
    }

    @Test
    void commandLineOverridesProfileConfiguration() {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(SmartHiringApplication.class)
                .web(WebApplicationType.NONE)
                .profiles("test")
                .run("--smart-hiring.role=worker", "--smart-hiring.ports.api=28000")) {
            SmartHiringProperties properties = context.getBean(SmartHiringProperties.class);
            assertThat(properties.role()).isEqualTo("worker");
            assertThat(properties.ports().api()).isEqualTo(28000);
        }
    }
}
