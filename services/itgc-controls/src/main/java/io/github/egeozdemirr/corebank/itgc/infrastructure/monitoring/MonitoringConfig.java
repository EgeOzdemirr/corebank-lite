package io.github.egeozdemirr.corebank.itgc.infrastructure.monitoring;

import io.github.egeozdemirr.corebank.jobs.RunOutcome;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import io.github.egeozdemirr.corebank.outbox.OutboxJobs;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The outbox's relay and cleanup run under the scheduled job metrics of libs/jobs (ADR-0018). */
@Configuration(proxyBeanMethods = false)
class MonitoringConfig {

    @Bean
    OutboxJobs outboxJobs(ScheduledJobMetrics metrics) {
        return OutboxJobs.of(metrics::requireMonitored, (job, work) -> metrics.runWithOutcome(job,
                () -> work.getAsBoolean() ? RunOutcome.SUCCEEDED : RunOutcome.FAILED));
    }
}
