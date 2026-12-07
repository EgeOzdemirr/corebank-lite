package io.github.egeozdemirr.corebank.audit.domain.trail;

/**
 * One published event as it was delivered: its envelope, and the whole message as it was published.
 *
 * <p>The payload is the exact message text, not parsed JSON: it is encrypted as it is and decrypts to these
 * characters, while a re-serialisation (key order, number format) would change them. It holds personal data and is
 * never stored like this (ADR-0014).
 */
public record AuditedEvent(EventEnvelope envelope, String payload) {

    public AuditedEvent {
        if (envelope == null) {
            throw new InvalidAuditEventException(InvalidAuditEventException.Violation.MISSING_FIELD, "envelope");
        }
        if (payload == null) {
            throw new InvalidAuditEventException(InvalidAuditEventException.Violation.MISSING_FIELD, "payload");
        }
    }

    /** Never the payload: records end up in logs and assertion messages. */
    @Override
    public String toString() {
        return "AuditedEvent[" + envelope + ", payload withheld]";
    }
}
