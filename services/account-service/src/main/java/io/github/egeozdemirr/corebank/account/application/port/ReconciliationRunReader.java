package io.github.egeozdemirr.corebank.account.application.port;

import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunSummary;
import java.util.Optional;

/** Reads recorded reconciliation runs (ADR-0023). */
public interface ReconciliationRunReader {

    /** The run that finished last; empty before the first run. */
    Optional<ReconciliationRunSummary> findLatest();
}
