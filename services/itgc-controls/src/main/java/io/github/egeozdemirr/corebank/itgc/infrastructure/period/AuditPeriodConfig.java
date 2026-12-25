package io.github.egeozdemirr.corebank.itgc.infrastructure.period;

import io.github.egeozdemirr.corebank.itgc.application.RegisterAuditPeriodService;
import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Registers the period of audit-period.yml while the service starts; a changed version stops the start. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AuditPeriodProperties.class)
class AuditPeriodConfig {

    @Bean
    AuditPeriod auditPeriod(AuditPeriodProperties properties, RegisterAuditPeriodService registration) {
        return registration.register(properties.toDomain());
    }
}
