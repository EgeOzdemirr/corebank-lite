package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHead;
import java.util.List;

/** Reads the audit trail in chain order, for verification. */
public interface AuditTrailReader {

    /** The stored chain head, read without a lock. */
    ChainHead readHead();

    /** Up to {@code limit} records with a sequence number above {@code sequenceNumber}, in sequence order. */
    List<AuditRecord> readAfter(long sequenceNumber, int limit);
}
