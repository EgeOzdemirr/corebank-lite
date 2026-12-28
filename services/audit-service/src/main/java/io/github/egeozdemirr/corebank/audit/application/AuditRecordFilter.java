package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.domain.subject.Subject;
import java.util.Optional;

/**
 * Which audit records to list; a null field does not restrict. The first two are envelope columns, and what a record is
 * about is in the index by subject (ADR-0039), so the filter never needs a message decrypted.
 */
public record AuditRecordFilter(String correlationId, String eventType, Subject subject) {

    public static final AuditRecordFilter EVERY_RECORD = new AuditRecordFilter(null, null, null);

    public Optional<String> correlationIdIfRestricted() {
        return Optional.ofNullable(correlationId);
    }

    public Optional<String> eventTypeIfRestricted() {
        return Optional.ofNullable(eventType);
    }

    public Optional<Subject> subjectIfRestricted() {
        return Optional.ofNullable(subject);
    }
}
