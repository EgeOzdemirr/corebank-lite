package io.github.egeozdemirr.corebank.audit.application;

import java.util.Optional;

/**
 * Which audit records to list; a null field does not restrict. Both fields are envelope columns, readable without a
 * key, so the filter never needs a message decrypted.
 */
public record AuditRecordFilter(String correlationId, String eventType) {

    public static final AuditRecordFilter EVERY_RECORD = new AuditRecordFilter(null, null);

    public Optional<String> correlationIdIfRestricted() {
        return Optional.ofNullable(correlationId);
    }

    public Optional<String> eventTypeIfRestricted() {
        return Optional.ofNullable(eventType);
    }
}
