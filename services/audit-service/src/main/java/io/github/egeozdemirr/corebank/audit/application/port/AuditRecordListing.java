package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.application.AuditRecordFilter;
import io.github.egeozdemirr.corebank.audit.application.PageQuery;
import io.github.egeozdemirr.corebank.audit.application.PageResult;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;

/** Pages of audit records, newest (highest sequence number) first. */
public interface AuditRecordListing {

    PageResult<AuditRecord> listNewestFirst(AuditRecordFilter filter, PageQuery pageQuery);
}
