package io.github.egeozdemirr.corebank.audit.application;

import java.util.Objects;
import java.util.OptionalLong;

/**
 * One page of the audit records that match a filter.
 *
 * @param upTo the highest sequence number to list, from the first page's answer; empty for the whole trail as it is
 *             now. Every read adds a record, so without it each page would be cut from another list
 */
public record AuditRecordQuery(AuditRecordFilter filter, PageQuery page, OptionalLong upTo) {

    public AuditRecordQuery {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(page, "page");
        Objects.requireNonNull(upTo, "upTo");
    }
}
