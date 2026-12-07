package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * How long the oldest unpublished outbox event has been waiting (ADR-0007, ADR-0018), read from the database at every
 * scrape. It rises when the relay is stopped, failing or slower than the service writes events, whatever the relay
 * itself reports; zero when nothing waits.
 */
@Component
final class OutboxBacklogMetrics {

    static final String OLDEST_UNPUBLISHED_AGE_METER = "corebank.outbox.oldest.unpublished.age";

    private final JdbcOutboxRelayStore store;
    private final Clock clock;

    OutboxBacklogMetrics(JdbcOutboxRelayStore store, Clock clock, MeterRegistry meters) {
        this.store = store;
        this.clock = clock;
        Gauge.builder(OLDEST_UNPUBLISHED_AGE_METER, this, OutboxBacklogMetrics::oldestUnpublishedAgeSeconds)
                .description("How long the oldest outbox event not yet published to Kafka has been waiting")
                .baseUnit("seconds")
                .register(meters);
    }

    long oldestUnpublishedAgeSeconds() {
        return store.oldestUnpublishedOccurredAt()
                .map(occurredAt -> Duration.between(occurredAt, clock.instant()).toSeconds())
                .orElse(0L);
    }
}
