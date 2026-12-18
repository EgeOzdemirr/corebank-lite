package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.detection.MonitoredEvent;
import io.micrometer.core.instrument.Counter;
import java.time.Duration;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Named;
import org.apache.kafka.streams.kstream.Produced;
import org.apache.kafka.streams.state.Stores;

/**
 * The front of detection (ADR-0028): the monitored topics in event time, each message checked against its topic's
 * envelope, the invalid ones to the dead-letter topic and the rest once per event id. Rules attach to the stream this
 * returns. Messages are read as bytes, so reading never fails and an invalid one reaches the dead-letter topic
 * unchanged; everything else that fails is the stream thread's failure, which is retried (ADR-0010).
 */
final class DetectionTopology {

    static final String SEEN_EVENT_IDS = "seen-event-ids";

    private final EventEnvelopeReader reader;
    private final DetectionProperties properties;
    private final Counter deadLettered;
    private final DetectionStores stores;

    DetectionTopology(EventEnvelopeReader reader, DetectionProperties properties, Counter deadLettered,
                      DetectionStores stores) {
        this.reader = reader;
        this.properties = properties;
        this.deadLettered = deadLettered;
        this.stores = stores;
    }

    KStream<String, MonitoredEvent> monitoredEvents(StreamsBuilder builder) {
        Duration window = properties.deduplicationWindow();
        builder.addStateStore(Stores.windowStoreBuilder(stores.windowStore(SEEN_EVENT_IDS, window), Serdes.String(),
                Serdes.Long()));
        KStream<String, CheckedEvent> checked = builder.stream(MonitoredTopics.names(),
                        Consumed.with(Serdes.String(), Serdes.ByteArray())
                                .withTimestampExtractor(new OccurredAtTimestampExtractor(reader))
                                .withName("monitored-topics"))
                .processValues(() -> new EnvelopeCheck(reader), Named.as("envelope-check"));
        checked.flatMapValues(CheckedEvent::refused, Named.as("refused-events"))
                .processValues(() -> new DeadLetterRouting(deadLettered), Named.as("dead-letter-routing"))
                .to(properties.deadLetterTopic(), Produced.with(Serdes.String(), Serdes.ByteArray())
                        .withName("dead-letters"));
        return checked.flatMapValues(CheckedEvent::accepted, Named.as("accepted-events"))
                .processValues(() -> new Deduplication(SEEN_EVENT_IDS, window), Named.as("deduplication"),
                        SEEN_EVENT_IDS);
    }
}
