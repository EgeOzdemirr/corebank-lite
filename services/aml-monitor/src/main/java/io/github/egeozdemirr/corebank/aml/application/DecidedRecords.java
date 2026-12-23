package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.RecordDeletion;
import java.time.Instant;
import java.util.List;

/**
 * Deletes the records of decided alerts for good, the oldest decision first (ADR-0034). A record whose evidence key or
 * parties still wait for their own end waits for them, so that nothing goes without its trace.
 */
public interface DecidedRecords {

    List<RecordDeletion> deleteCases(Instant closedBefore, Instant now, int limit);

    List<RecordDeletion> deleteDismissals(Instant decidedBefore, Instant now, int limit);
}
