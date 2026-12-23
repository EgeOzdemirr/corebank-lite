package io.github.egeozdemirr.corebank.aml.infrastructure.casework;

import io.github.egeozdemirr.corebank.aml.application.ReviewSample;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Triage and cases (ADR-0032). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CaseworkProperties.class)
class CaseworkConfig {

    @Bean
    ReviewSample reviewSample(CaseworkProperties properties) {
        return new RandomReviewSample(properties.dismissalReviewPercent());
    }
}
