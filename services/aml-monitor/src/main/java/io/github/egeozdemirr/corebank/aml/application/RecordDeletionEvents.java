package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.RecordDeletion;

/** Announces each deleted record in the transaction that deletes it: ids and times only (ADR-0034). */
public interface RecordDeletionEvents {

    void deleted(RecordDeletion deletion);
}
