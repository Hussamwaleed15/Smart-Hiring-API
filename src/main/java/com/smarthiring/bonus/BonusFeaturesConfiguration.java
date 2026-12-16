package com.smarthiring.bonus;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class BonusFeaturesConfiguration {

    @Bean
    @ConditionalOnMissingBean(BonusFeaturesService.class)
    public BonusFeaturesService bonusFeaturesService() {
        return new BonusFeaturesService();
    }
}
