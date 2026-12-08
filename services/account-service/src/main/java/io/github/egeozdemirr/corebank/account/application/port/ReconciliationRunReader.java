package io.github.egeozdemirr.corebank.account.application.port;

import io.github.egeozdemirr.corebank.account.application.PageQuery;
import io.github.egeozdemirr.corebank.account.application.PageResult;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRun;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunId;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunSummary;
import java.util.Optional;

/** Reads recorded reconciliation runs (ADR-0023). */
public interface ReconciliationRunReader {

    /** The run that finished last; empty before the first run. */
    Optional<ReconciliationRunSummary> findLatest();

    /** Runs without their findings, the one that finished last first. */
    PageResult<ReconciliationRunSummary> listNewestFirst(PageQuery pageQuery);

    /** A run with every difference it found, in the order the run listed them. */
    Optional<ReconciliationRun> findById(ReconciliationRunId runId);
}
