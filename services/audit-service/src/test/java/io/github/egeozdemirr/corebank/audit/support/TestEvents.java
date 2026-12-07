package io.github.egeozdemirr.corebank.audit.support;

import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import java.nio.charset.StandardCharsets;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.time.Instant;
import java.util.UUID;

/** Synthetic events and messages for tests. The payload text marks where personal data would sit in a real event. */
public final class TestEvents {

    public static final Instant OCCURRED_AT = Instant.parse("2026-12-04T09:15:30.123456Z");
    public static final String CORRELATION_ID = "corr-audit-test";
    public static final String ACTOR = "maker-1";

    /** Stands in for an IBAN or a name in the payload; must never appear in a log line. */
    public static final String PERSONAL_DATA_MARKER = "TR990999990000PII0000000001";

    private TestEvents() {
    }

    public static AuditedEvent event(UUID eventId) {
        return event(eventId, EventCatalog.TRANSFER_POSTED_V1);
    }

    public static AuditedEvent event(UUID eventId, EventCatalog definition) {
        return new AuditedEvent(envelope(eventId, definition), message(eventId, definition));
    }

    public static EventEnvelope envelope(UUID eventId) {
        return envelope(eventId, EventCatalog.TRANSFER_POSTED_V1);
    }

    public static EventEnvelope envelope(UUID eventId, EventCatalog definition) {
        return new EventEnvelope(eventId, definition.eventType(), definition.schemaVersion(), definition.topic(),
                OCCURRED_AT, CORRELATION_ID, ACTOR);
    }

    /** Stand-in ciphertext for domain tests, which only need bytes the hash covers. */
    public static EncryptedPayload ciphertext(String marker) {
        return new EncryptedPayload(("ciphertext:" + marker).getBytes(StandardCharsets.UTF_8));
    }

    /** A message as an outbox relay publishes it: the envelope, and a payload holding personal data. */
    public static String message(UUID eventId, EventCatalog definition) {
        return message(eventId, definition.eventType(), definition.schemaVersion());
    }

    public static String message(UUID eventId, String eventType, int schemaVersion) {
        return """
                {"eventId":"%s","eventType":"%s","schemaVersion":%d,"occurredAt":"%s","correlationId":"%s",\
                "actorUserId":"%s","payload":{"sourceIban":"%s"}}"""
                .formatted(eventId, eventType, schemaVersion, OCCURRED_AT, CORRELATION_ID, ACTOR,
                        PERSONAL_DATA_MARKER);
    }
}
