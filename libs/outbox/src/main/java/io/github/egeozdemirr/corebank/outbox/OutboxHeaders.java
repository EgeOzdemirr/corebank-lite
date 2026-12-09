package io.github.egeozdemirr.corebank.outbox;

/** The Kafka headers the relay sets on every event; the message key is the event's partition key. */
public final class OutboxHeaders {

    public static final String EVENT_ID = "eventId";
    public static final String EVENT_TYPE = "eventType";
    public static final String SCHEMA_VERSION = "schemaVersion";
    /** W3C trace context (ADR-0019); consumers continue the trace of the request that wrote the event. */
    public static final String TRACEPARENT = "traceparent";

    private OutboxHeaders() {
    }
}
