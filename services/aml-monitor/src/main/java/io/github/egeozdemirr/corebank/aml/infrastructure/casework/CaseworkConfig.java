package io.github.egeozdemirr.corebank.aml.infrastructure.casework;

import io.github.egeozdemirr.corebank.aml.application.ClosureBacklog;
import io.github.egeozdemirr.corebank.aml.application.PartyNameRefusalWatch;
import io.github.egeozdemirr.corebank.aml.application.ReviewSample;
import io.github.egeozdemirr.corebank.aml.domain.casework.PartyRetention;
import io.github.egeozdemirr.corebank.aml.domain.casework.RecordRetention;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Triage and cases (ADR-0032). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({CaseworkProperties.class, PartyNameRefusalProperties.class})
class CaseworkConfig {

    @Bean
    ReviewSample reviewSample(CaseworkProperties properties) {
        return new RandomReviewSample(properties.dismissalReviewPercent());
    }

    @Bean
    CaseworkMetrics caseworkMetrics(ClosureBacklog backlog, Clock clock, CaseworkProperties properties,
                                    MeterRegistry meters) {
        return new CaseworkMetrics(backlog, clock, properties.closureApprovalAlertAfter(), meters);
    }

    @Bean
    PartyNameRefusalWatch partyNameRefusalWatch(PartyNameRefusalProperties properties, Clock clock,
                                                MeterRegistry meters) {
        return new PartyNameRefusalMetrics(properties, clock, meters);
    }

    @Bean
    RecordRetention recordRetention(CaseworkProperties properties) {
        return new RecordRetention(properties.caseRecordRetention());
    }

    @Bean
    PartyRetention partyRetention(CaseworkProperties properties) {
        return new PartyRetention(properties.falsePositiveRetention(), properties.truePositiveRetention());
    }
}
