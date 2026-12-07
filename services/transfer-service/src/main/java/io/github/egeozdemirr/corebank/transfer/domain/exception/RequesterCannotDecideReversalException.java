package io.github.egeozdemirr.corebank.transfer.domain.exception;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import java.io.Serial;

/** Segregation of duties: the user who requested a reversal cannot approve or reject it. */
public final class RequesterCannotDecideReversalException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public RequesterCannotDecideReversalException(ReversalId reversalId) {
        super(ErrorCategory.RULE_VIOLATION, "REQUESTER_CANNOT_DECIDE_REVERSAL",
                "Reversal " + reversalId + " must be decided by a user other than its requester");
    }
}
