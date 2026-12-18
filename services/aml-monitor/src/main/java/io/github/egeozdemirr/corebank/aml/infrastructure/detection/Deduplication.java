package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.detection.MonitoredEvent;
import java.time.Duration;
import java.time.Instant;
import org.apache.kafka.streams.processor.api.FixedKeyProcessor;
import org.apache.kafka.streams.processor.api.FixedKeyProcessorContext;
import org.apache.kafka.streams.processor.api.FixedKeyRecord;
import org.apache.kafka.streams.state.WindowStore;
import org.apache.kafka.streams.state.WindowStoreIterator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Passes each event id once (ADR-0010): the relays publish at least once, so the same event can arrive twice. Seen ids
 * are kept in a window store, by the event's time, for longer than the topics keep events (ADR-0028); its changelog
 * holds ids and times only. An event further than the window from the latest one of its partition is no longer
 * compared, and passes.
 */
final class Deduplication implements FixedKeyProcessor<String, MonitoredEvent, MonitoredEvent> {

    private static final Logger LOG = LoggerFactory.getLogger(Deduplication.class);

    private final String storeName;
    private final Duration window;
    private FixedKeyProcessorContext<String, MonitoredEvent> context;
    private WindowStore<String, Long> seenEventIds;

    Deduplication(String storeName, Duration window) {
        this.storeName = storeName;
        this.window = window;
    }

    @Override
    public void init(FixedKeyProcessorContext<String, MonitoredEvent> context) {
        this.context = context;
        this.seenEventIds = context.getStateStore(storeName);
    }

    @Override
    public void process(FixedKeyRecord<String, MonitoredEvent> record) {
        String eventId = record.value().eventId().toString();
        Instant occurredAt = Instant.ofEpochMilli(record.timestamp());
        if (seenBefore(eventId, occurredAt)) {
            LOG.debug("Duplicate event skipped: eventId={}", eventId);
            return;
        }
        seenEventIds.put(eventId, record.timestamp(), record.timestamp());
        context.forward(record);
    }

    private boolean seenBefore(String eventId, Instant occurredAt) {
        try (WindowStoreIterator<Long> earlier = seenEventIds.fetch(eventId, occurredAt.minus(window),
                occurredAt.plus(window))) {
            return earlier.hasNext();
        }
    }
}
