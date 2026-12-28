package io.github.egeozdemirr.corebank.audit.application;

import java.util.Objects;
import java.util.OptionalLong;

/**
 * A page of audit records for a viewer; {@code upTo} and {@code unindexedRecords} as in {@link ListedAuditRecords}.
 */
public record AuditRecordList(PageResult<AuditRecordView> page, long upTo, OptionalLong unindexedRecords) {

    public AuditRecordList {
        Objects.requireNonNull(page, "page");
        Objects.requireNonNull(unindexedRecords, "unindexedRecords");
    }
}
