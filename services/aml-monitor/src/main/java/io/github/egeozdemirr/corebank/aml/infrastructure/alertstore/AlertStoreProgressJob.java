package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.ProgressGauges;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Measures how far the alert store has come, for the alarm {@code CorebankAmlAlertStoreBehind} (ADR-0018, ADR-0028):
 * an alert that was raised but not stored reaches no analyst, while detection looks healthy. Every instance measures
 * the whole group, so the job needs no lock. The alarms of the job itself report a measurement that fails.
 */
@Component
class AlertStoreProgressJob {

    static final String JOB = "aml-alert-store-progress";
    static final String PROCESSED_OFFSET = "aml.alert.store.processed.offset";
    static final String END_OFFSET = "aml.alert.store.end.offset";

    private final AlertStoreProgress progress;
    private final ScheduledJobMetrics jobMetrics;
    private final ProgressGauges gauges;

    AlertStoreProgressJob(AlertStoreProgress progress, ScheduledJobMetrics jobMetrics, MeterRegistry meters) {
        this.progress = progress;
        this.jobMetrics = jobMetrics;
        this.gauges = new ProgressGauges(PROCESSED_OFFSET, END_OFFSET, meters);
        jobMetrics.requireMonitored(JOB);
    }

    @Scheduled(fixedDelayString = "${corebank.aml.alert-store-progress.interval}",
            initialDelayString = "${corebank.aml.alert-store-progress.initial-delay}")
    void run() {
        jobMetrics.run(JOB, () -> gauges.show(progress::read));
    }
}
