package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.domain.subject.IndexEntry;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import io.github.egeozdemirr.corebank.audit.domain.subject.RecordSubjects;
import java.util.Set;

/** Which audit records are about what (ADR-0039). */
public interface SubjectIndex {

    /** Adds a record just appended to every generation in use that has the current key. */
    void add(long sequenceNumber, RecordSubjects subjects);

    /** Adds a record from the chain to a generation that is being filled. */
    void fill(IndexGeneration generation, long sequenceNumber, RecordSubjects subjects);

    /** The entries a record with these subjects has to have. */
    Set<IndexEntry> entriesFor(long sequenceNumber, RecordSubjects subjects);

    /** The entries a generation has for the sequence numbers above {@code after}, up to {@code upTo}. */
    Set<IndexEntry> entries(IndexGeneration generation, long after, long upTo);
}
