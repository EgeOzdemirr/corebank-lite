package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * An outbox row the relay has claimed but not yet published. {@code payload} is the complete event message (envelope
 * and payload) as the outbox adapter wrote it, decrypted; the relay forwards it unchanged. It holds personal data, so
 * {@link #toString()} leaves it out. {@code traceParent} is the W3C traceparent of the work that wrote the event, or
 * null if it was not traced (ADR-0019).
 */
record PendingOutboxEvent(UUID id, long sequenceNumber, String topic, String partitionKey, String eventType,
                          int schemaVersion, String payload, String traceParent) {

    PendingOutboxEvent {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(topic, "topic");
        Objects.requireNonNull(partitionKey, "partitionKey");
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(payload, "payload");
    }

    Optional<String> traceParentIfTraced() {
        return Optional.ofNullable(traceParent);
    }

    @Override
    public String toString() {
        return "PendingOutboxEvent[id=" + id + ", sequenceNumber=" + sequenceNumber + ", topic=" + topic
                + ", eventType=" + eventType + ", schemaVersion=" + schemaVersion + "]";
    }
}
