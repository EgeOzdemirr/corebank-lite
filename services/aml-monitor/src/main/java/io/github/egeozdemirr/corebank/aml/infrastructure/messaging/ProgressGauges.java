package io.github.egeozdemirr.corebank.aml.infrastructure.messaging;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.MultiGauge.Row;
import io.micrometer.core.instrument.Tags;
import java.util.List;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

/**
 * Shows a consumer group's progress per partition, as two gauges an alarm compares: what is processed now with where
 * the topics ended some minutes ago (ADR-0028). A measurement that fails takes the gauges away instead of leaving old
 * numbers, which would say that the group keeps up.
 */
public class ProgressGauges {

    private static final String TOPIC_TAG = "topic";
    private static final String PARTITION_TAG = "partition";

    private final MultiGauge processed;
    private final MultiGauge ends;

    public ProgressGauges(String processedName, String endName, MeterRegistry meters) {
        this.processed = MultiGauge.builder(processedName)
                .description("Offset of the first event of the partition that is not finished")
                .register(meters);
        this.ends = MultiGauge.builder(endName)
                .description("Offset the next event of the partition will get")
                .register(meters);
    }

    public void show(Supplier<List<PartitionProgress>> measurement) {
        List<PartitionProgress> progress = List.of();
        try {
            progress = measurement.get();
        } finally {
            processed.register(rows(progress, PartitionProgress::processedUpTo), true);
            ends.register(rows(progress, PartitionProgress::end), true);
        }
    }

    private static List<Row<?>> rows(List<PartitionProgress> progress, ToLongFunction<PartitionProgress> offset) {
        return progress.stream().<Row<?>>map(measured -> Row.of(Tags.of(TOPIC_TAG, measured.partition().topic(),
                PARTITION_TAG, String.valueOf(measured.partition().partition())), offset.applyAsLong(measured)))
                .toList();
    }
}
