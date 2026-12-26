package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.application.AuditTrailRead;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;

/** Writes a read of the audit trail as a message of the form every other record's has: the envelope and a payload. */
public interface AuditTrailReadMessages {

    String messageOf(EventEnvelope envelope, AuditTrailRead read);
}
