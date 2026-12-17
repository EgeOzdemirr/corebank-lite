package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import java.time.Instant;
import java.util.Optional;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.streams.processor.TimestampExtractor;

/**
 * Detection runs in event time: a record's time is the envelope's {@code occurredAt}, not the time it reached Kafka
 * (ADR-0028). Topics are relayed apart, so a transfer can arrive before the opening of its account; the generator
 * replays months of history in minutes.
 *
 * <p>Kafka Streams drops a record whose time is negative, and an event must never be skipped (ADR-0010). A record
 * without a readable {@code occurredAt} therefore keeps the time Kafka gave it, and the envelope check sends it to the
 * dead-letter topic.
 */
final class OccurredAtTimestampExtractor implements TimestampExtractor {

    private static final long EARLIEST = 0L;

    private final EventEnvelopeReader reader;

    OccurredAtTimestampExtractor(EventEnvelopeReader reader) {
        this.reader = reader;
    }

    @Override
    public long extract(ConsumerRecord<Object, Object> record, long partitionTime) {
        Optional<Instant> occurredAt = record.value() instanceof byte[] message ? reader.occurredAt(message)
                : Optional.empty();
        return occurredAt.map(Instant::toEpochMilli)
                .orElseGet(() -> Math.max(EARLIEST, Math.max(record.timestamp(), partitionTime)));
    }
}
