package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;

/** Appends records to the audit trail; there is no update or delete. */
public interface AuditTrailWriter {

    void append(AuditRecord record);
}
