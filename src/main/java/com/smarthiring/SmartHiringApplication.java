package com.smarthiring;

import com.smarthiring.config.SmartHiringProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(SmartHiringProperties.class)
public class SmartHiringApplication {
    public static void main(String[] args) {
        SpringApplication.run(SmartHiringApplication.class, args);
    }
}
