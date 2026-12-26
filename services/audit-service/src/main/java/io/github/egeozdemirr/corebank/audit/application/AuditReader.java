package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.domain.viewing.ReadReason;
import java.util.Objects;

/**
 * Who reads the audit trail, and why.
 *
 * @param userId        the token's subject
 * @param reason        why the records are read
 * @param correlationId the correlation id of the request
 */
public record AuditReader(String userId, ReadReason reason, String correlationId) {

    public AuditReader {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(correlationId, "correlationId");
    }
}
