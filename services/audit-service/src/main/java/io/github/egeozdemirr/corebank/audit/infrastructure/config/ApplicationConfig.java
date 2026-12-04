package io.github.egeozdemirr.corebank.audit.infrastructure.config;

import io.github.egeozdemirr.corebank.audit.application.VerifyAuditChainService;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailReader;
import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(AuditVerificationProperties.class)
class ApplicationConfig {

    /**
     * Services ask the clock for "now" so tests can fix time; all timestamps are UTC. It ticks in microseconds because
     * PostgreSQL stores no finer digits, so a timestamp equals its stored copy and so does a hash computed over it.
     */
    @Bean
    Clock clock() {
        return Clock.tick(Clock.systemUTC(), Duration.of(1, ChronoUnit.MICROS));
    }

    @Bean
    VerifyAuditChainService verifyAuditChainService(AuditTrailReader trailReader,
                                                    AuditVerificationProperties properties) {
        return new VerifyAuditChainService(trailReader, properties.pageSize());
    }
}
