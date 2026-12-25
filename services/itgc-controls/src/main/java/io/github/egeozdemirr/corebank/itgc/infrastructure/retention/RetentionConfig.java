package io.github.egeozdemirr.corebank.itgc.infrastructure.retention;

import io.github.egeozdemirr.corebank.itgc.domain.retention.RetentionPolicy;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The periods ITGC-DAT-01 judges by. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RetentionProperties.class)
class RetentionConfig {

    @Bean
    RetentionPolicy retentionPolicy(RetentionProperties properties) {
        return new RetentionPolicy(properties.record(), properties.falsePositiveParties(), properties.grace());
    }
}
