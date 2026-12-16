package com.smarthiring.applications;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CvParsingConfiguration {

    @Bean
    public CvTextParser cvTextParser() {
        return new CvTextParser();
    }

    @Bean
    public ApplicationProfileResolutionService applicationProfileResolutionService(CvTextParser cvTextParser) {
        return new ApplicationProfileResolutionService(cvTextParser);
    }
}
