package io.github.egeozdemirr.corebank.account.domain.exception;

import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunId;
import java.io.Serial;

public final class ReconciliationRunNotFoundException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String ERROR_CODE = "RECONCILIATION_RUN_NOT_FOUND";

    public ReconciliationRunNotFoundException(ReconciliationRunId runId) {
        super(ErrorCategory.NOT_FOUND, ERROR_CODE, "Reconciliation run not found: " + runId);
    }
}
