package io.github.egeozdemirr.corebank.account.application.port;

import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRun;

/** Records finished reconciliation runs; a recorded run is never changed (ADR-0023). */
public interface ReconciliationRunWriter {

    void record(ReconciliationRun run);
}
