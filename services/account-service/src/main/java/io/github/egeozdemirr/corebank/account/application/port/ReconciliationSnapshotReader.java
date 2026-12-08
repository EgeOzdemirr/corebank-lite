package io.github.egeozdemirr.corebank.account.application.port;

import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationFindings;

/** Compares the stored balances and the ledger (ADR-0023). */
public interface ReconciliationSnapshotReader {

    /**
     * Runs every check of {@link io.github.egeozdemirr.corebank.account.domain.reconciliation.ImbalanceCheck} against
     * one snapshot of the books. Must be called inside a repeatable-read transaction, so that postings committed while
     * the checks run are either seen by all of them or by none; implementations refuse any other caller.
     */
    ReconciliationFindings readFindings();
}
