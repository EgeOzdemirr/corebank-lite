package io.github.egeozdemirr.corebank.audit.application;

import java.util.Objects;

/** A page of audit records for a viewer, and the highest sequence number the list it belongs to goes up to. */
public record AuditRecordList(PageResult<AuditRecordView> page, long upTo) {

    public AuditRecordList {
        Objects.requireNonNull(page, "page");
    }
}
