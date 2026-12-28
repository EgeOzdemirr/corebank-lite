package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.domain.subject.GenerationReason;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexDifference;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexRequirements;
import java.time.Instant;
import java.util.Optional;

/** The builds of the subject index: one answers searches while the next is filled (ADR-0039). */
public interface IndexGenerations {

    /** The newest generation in use: the one being filled, or else the active one. */
    Optional<IndexGeneration> newest();

    Optional<IndexGeneration> active();

    /**
     * Starts a generation for the records up to {@code backfillUpTo}. It retires one that is still being filled, and one
     * with another key: that one answers nothing and lacks the records since, so it must not return with its key.
     */
    IndexGeneration start(GenerationReason reason, IndexRequirements requirements, long backfillUpTo, Instant at);

    IndexGeneration filledUpTo(IndexGeneration generation, long sequenceNumber);

    /** From now on this generation answers searches and the one before it is retired. */
    void activate(IndexGeneration generation, Instant at);

    IndexDifference difference(IndexGeneration generation, IndexGeneration before);

    /** How many records' subjects are not, or not all, known. */
    long unindexedRecords(IndexGeneration generation);

    /** Removes what retired generations indexed; returns how many rows that were. */
    int removeRetired();
}
