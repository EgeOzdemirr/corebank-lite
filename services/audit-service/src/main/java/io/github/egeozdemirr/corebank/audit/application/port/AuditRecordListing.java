package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.application.AuditRecordFilter;
import io.github.egeozdemirr.corebank.audit.application.PageQuery;
import io.github.egeozdemirr.corebank.audit.application.PageResult;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;

/** Pages of audit records, newest (highest sequence number) first. */
public interface AuditRecordListing {

    /** Only records up to the sequence number {@code upTo}, so that the pages of a list are cut from the same one. */
    PageResult<AuditRecord> listNewestFirst(AuditRecordFilter filter, PageQuery pageQuery, long upTo);
}
