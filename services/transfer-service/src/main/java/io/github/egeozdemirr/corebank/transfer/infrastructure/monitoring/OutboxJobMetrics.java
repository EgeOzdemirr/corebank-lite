package io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring;

import io.github.egeozdemirr.corebank.outbox.OutboxJobs;
import java.util.function.BooleanSupplier;
import org.springframework.stereotype.Component;

/** The outbox library's relay and cleanup are monitored like every other scheduled job of the service (ADR-0018). */
@Component
class OutboxJobMetrics implements OutboxJobs {

    private final ScheduledJobMetrics metrics;

    OutboxJobMetrics(ScheduledJobMetrics metrics) {
        this.metrics = metrics;
    }

    @Override
    public void requireMonitored(String job) {
        metrics.requireMonitored(job);
    }

    @Override
    public void run(String job, Runnable work) {
        metrics.run(job, work);
    }

    @Override
    public void runReportingSuccess(String job, BooleanSupplier work) {
        metrics.runWithOutcome(job, () -> work.getAsBoolean() ? RunOutcome.SUCCEEDED : RunOutcome.FAILED);
    }
}
