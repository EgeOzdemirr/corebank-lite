package io.github.egeozdemirr.corebank.transfer.domain.exception;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import java.io.Serial;

/** The reversal state machine does not allow this step from the reversal's current status. */
public final class InvalidReversalTransitionException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public InvalidReversalTransitionException(ReversalId reversalId, ReversalStatus from, ReversalStatus to) {
        super(ErrorCategory.CONFLICT, "INVALID_REVERSAL_TRANSITION",
                "Reversal " + reversalId + " cannot move from " + from + " to " + to);
    }
}
