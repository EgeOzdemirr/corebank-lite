package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.GroupProgress;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.ProgressGauges;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Measures how far detection has come, for the alarm {@code CorebankAmlDetectionBehind} (ADR-0018, ADR-0028), which
 * compares what is processed now with where the topics ended ten minutes ago. Every instance measures the whole group,
 * so the job needs no lock. The alarms of the job itself report a measurement that fails.
 */
@Component
class DetectionProgressJob {

    static final String JOB = "aml-detection-progress";
    static final String PROCESSED_OFFSET = "aml.detection.processed.offset";
    static final String END_OFFSET = "aml.detection.end.offset";

    private final GroupProgress groupProgress;
    private final String detectionGroup;
    private final ScheduledJobMetrics jobMetrics;
    private final ProgressGauges gauges;

    DetectionProgressJob(GroupProgress groupProgress,
                         @Value("${spring.kafka.streams.application-id}") String detectionGroup,
                         ScheduledJobMetrics jobMetrics, MeterRegistry meters) {
        this.groupProgress = groupProgress;
        this.detectionGroup = detectionGroup;
        this.jobMetrics = jobMetrics;
        this.gauges = new ProgressGauges(PROCESSED_OFFSET, END_OFFSET, meters);
        jobMetrics.requireMonitored(JOB);
    }

    @Scheduled(fixedDelayString = "${corebank.aml.detection-progress.interval}",
            initialDelayString = "${corebank.aml.detection-progress.initial-delay}")
    void run() {
        jobMetrics.run(JOB, () -> gauges.show(() -> groupProgress.read(detectionGroup, MonitoredTopics.names())));
    }
}
