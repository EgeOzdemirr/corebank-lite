package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.infrastructure.detection.DetectionOffsets.PartitionProgress;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.MultiGauge.Row;
import io.micrometer.core.instrument.Tags;
import java.util.List;
import java.util.function.ToLongFunction;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Measures how far detection has come, for the alarm {@code CorebankAmlDetectionBehind} (ADR-0018, ADR-0028), which
 * compares what is processed now with where the topics ended ten minutes ago. Every instance measures the whole group,
 * so the job needs no lock. A measurement that fails takes the gauges away instead of leaving old numbers, and the
 * alarms of the job itself report it.
 */
@Component
class DetectionProgressJob {

    static final String JOB = "aml-detection-progress";
    static final String PROCESSED_OFFSET = "aml.detection.processed.offset";
    static final String END_OFFSET = "aml.detection.end.offset";
    private static final String TOPIC_TAG = "topic";
    private static final String PARTITION_TAG = "partition";

    private final DetectionOffsets offsets;
    private final ScheduledJobMetrics jobMetrics;
    private final MultiGauge processed;
    private final MultiGauge ends;

    DetectionProgressJob(DetectionOffsets offsets, ScheduledJobMetrics jobMetrics, MeterRegistry meters) {
        this.offsets = offsets;
        this.jobMetrics = jobMetrics;
        this.processed = MultiGauge.builder(PROCESSED_OFFSET)
                .description("Offset of the first event of the partition that detection has not finished")
                .register(meters);
        this.ends = MultiGauge.builder(END_OFFSET)
                .description("Offset the next event of the partition will get")
                .register(meters);
        jobMetrics.requireMonitored(JOB);
    }

    @Scheduled(fixedDelayString = "${corebank.aml.detection-progress.interval}",
            initialDelayString = "${corebank.aml.detection-progress.initial-delay}")
    void run() {
        jobMetrics.run(JOB, this::measure);
    }

    private void measure() {
        List<PartitionProgress> progress = List.of();
        try {
            progress = offsets.read();
        } finally {
            show(progress);
        }
    }

    private void show(List<PartitionProgress> progress) {
        processed.register(rows(progress, PartitionProgress::processedUpTo), true);
        ends.register(rows(progress, PartitionProgress::end), true);
    }

    private static List<Row<?>> rows(List<PartitionProgress> progress, ToLongFunction<PartitionProgress> offset) {
        return progress.stream().<Row<?>>map(measured -> Row.of(Tags.of(TOPIC_TAG, measured.partition().topic(),
                PARTITION_TAG, String.valueOf(measured.partition().partition())), offset.applyAsLong(measured)))
                .toList();
    }
}
