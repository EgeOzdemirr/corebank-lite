package io.github.egeozdemirr.corebank.audit.api;

import com.fasterxml.jackson.annotation.JsonRawValue;
import io.github.egeozdemirr.corebank.audit.application.AuditRecordView;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * One audit record for a viewer: the envelope as stored, the record's place in the chain, and the message with every
 * IBAN and name masked (ADR-0021).
 */
public record AuditRecordResponse(
        long sequenceNumber,
        UUID eventId,
        String eventType,
        int schemaVersion,
        String topic,
        Instant occurredAt,
        String correlationId,
        String actorUserId,
        Instant recordedAt,
        String hashFormat,
        String recordHash,
        boolean messageReadable,
        @Schema(description = "The published message with IBANs and names masked; null when it cannot be read.",
                type = "object", nullable = true)
        @JsonRawValue
        String message) {

    static AuditRecordResponse from(AuditRecordView view) {
        AuditRecord record = view.record();
        EventEnvelope envelope = record.envelope();
        return new AuditRecordResponse(record.sequenceNumber(), envelope.eventId(), envelope.eventType(),
                envelope.schemaVersion(), envelope.topic(), envelope.occurredAt(), envelope.correlationId(),
                envelope.actorUserId(), record.recordedAt(), record.hashFormat().tag(), record.hash().hex(),
                view.maskedMessageIfReadable().isPresent(), view.maskedMessage());
    }
}
