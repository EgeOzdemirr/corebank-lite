package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import java.util.Objects;
import java.util.Optional;

/**
 * An audit record as a viewer sees it: the record, and its message with every personal value masked (ADR-0021).
 *
 * @param maskedMessage the masked message, or null when it cannot be read (an unknown key or a changed ciphertext);
 *                      the chain check reports such a record, not the viewer
 */
public record AuditRecordView(AuditRecord record, String maskedMessage) {

    public AuditRecordView {
        Objects.requireNonNull(record, "record");
    }

    public Optional<String> maskedMessageIfReadable() {
        return Optional.ofNullable(maskedMessage);
    }
}
