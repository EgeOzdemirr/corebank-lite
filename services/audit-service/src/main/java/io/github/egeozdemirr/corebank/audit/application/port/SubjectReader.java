package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.domain.subject.RecordSubjects;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;

/**
 * Reads from an event's message what it is about (ADR-0039). The same message gives the same subjects whenever it is
 * read, before it is encrypted or from the chain years later; that is what makes the index reproducible.
 */
public interface SubjectReader {

    RecordSubjects subjectsOf(AuditedEvent event);

    /** Decrypts the stored message; one that cannot be read is an answer, not an error. */
    RecordSubjects subjectsOf(AuditRecord record);
}
