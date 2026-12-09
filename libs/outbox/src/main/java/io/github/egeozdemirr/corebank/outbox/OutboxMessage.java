package io.github.egeozdemirr.corebank.outbox;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * An event to publish, as the service's outbox adapter built it from its contract. {@code message} is the complete
 * event (envelope and payload) in JSON and may hold personal data, so {@link #toString()} leaves it out.
 *
 * @param eventId       the envelope's eventId; consumers deduplicate on it across the relay's retries
 * @param partitionKey  the Kafka key: the events of one key reach Kafka in the order they were written
 * @param aggregateType the kind of business object the event is about, for operators reading the table
 */
public record OutboxMessage(UUID eventId, String eventType, int schemaVersion, String topic, String partitionKey,
                            String aggregateType, UUID aggregateId, String message, Instant occurredAt) {

    public OutboxMessage {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(topic, "topic");
        Objects.requireNonNull(partitionKey, "partitionKey");
        Objects.requireNonNull(aggregateType, "aggregateType");
        Objects.requireNonNull(aggregateId, "aggregateId");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }

    @Override
    public String toString() {
        return "OutboxMessage[eventId=" + eventId + ", eventType=" + eventType + ", schemaVersion=" + schemaVersion
                + ", topic=" + topic + "]";
    }
}
