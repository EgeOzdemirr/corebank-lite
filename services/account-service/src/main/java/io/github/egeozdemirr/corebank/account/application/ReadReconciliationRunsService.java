package io.github.egeozdemirr.corebank.account.application;

import io.github.egeozdemirr.corebank.account.application.port.ReconciliationRunReader;
import io.github.egeozdemirr.corebank.account.domain.exception.ReconciliationRunNotFoundException;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRun;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunId;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunSummary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The results of the nightly reconciliation for auditors and the monitoring component (P4) (ADR-0023). Reading only:
 * runs are recorded by the job and never changed.
 */
@Service
@Transactional(readOnly = true)
public class ReadReconciliationRunsService {

    private final ReconciliationRunReader runs;

    public ReadReconciliationRunsService(ReconciliationRunReader runs) {
        this.runs = runs;
    }

    public PageResult<ReconciliationRunSummary> listRuns(PageQuery pageQuery) {
        return runs.listNewestFirst(pageQuery);
    }

    public ReconciliationRun getRun(ReconciliationRunId runId) {
        return runs.findById(runId).orElseThrow(() -> new ReconciliationRunNotFoundException(runId));
    }
}
