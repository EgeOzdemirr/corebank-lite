package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.domain.viewing.ReadReason;
import java.util.Objects;

/**
 * What a read of the audit trail is recorded with (ADR-0021). The trail never changes, so filter, page and {@code upTo}
 * name exactly the records that were shown.
 */
public record AuditTrailRead(ReadReason reason, AuditRecordFilter filter, PageQuery page, long upTo, int returned,
                             long totalRecords) {

    public AuditTrailRead {
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(page, "page");
    }
}
