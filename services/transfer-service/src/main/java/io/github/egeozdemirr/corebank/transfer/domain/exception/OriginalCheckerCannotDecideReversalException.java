package io.github.egeozdemirr.corebank.transfer.domain.exception;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import java.io.Serial;

/** Segregation of duties: whoever approved a transfer cannot approve or reject its reversal (ADR-0016). */
public final class OriginalCheckerCannotDecideReversalException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public OriginalCheckerCannotDecideReversalException(ReversalId reversalId) {
        super(ErrorCategory.RULE_VIOLATION, "ORIGINAL_CHECKER_CANNOT_DECIDE_REVERSAL",
                "Reversal " + reversalId
                        + " must be decided by a user other than the checker of the reversed transfer");
    }
}
