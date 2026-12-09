package io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring;

import io.github.egeozdemirr.corebank.jobs.RunOutcome;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import io.github.egeozdemirr.corebank.outbox.OutboxJobs;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Metrics of the scheduled jobs and of the work waiting for a person (ADR-0018). */
@Configuration
@EnableConfigurationProperties(ManualWorkMonitoringProperties.class)
class MonitoringConfig {

    @Bean
    ManualWorkMetrics manualWorkMetrics(ManualWorkStatistics statistics, Clock clock,
                                        ManualWorkMonitoringProperties properties, MeterRegistry meters) {
        return new ManualWorkMetrics(statistics, clock, properties, meters);
    }

    /** The outbox library's relay and cleanup are monitored like every other scheduled job of the service. */
    @Bean
    OutboxJobs outboxJobs(ScheduledJobMetrics metrics) {
        return OutboxJobs.of(metrics::requireMonitored, (job, work) -> metrics.runWithOutcome(job,
                () -> work.getAsBoolean() ? RunOutcome.SUCCEEDED : RunOutcome.FAILED));
    }
}
