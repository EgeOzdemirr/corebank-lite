package io.github.egeozdemirr.corebank.transfer.domain.exception;

import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.io.Serial;
import java.time.Duration;

/** Too late: a transfer can be reversed only within the reversal window after its posting (ADR-0016). */
public final class ReversalWindowClosedException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ReversalWindowClosedException(TransferId transferId, Duration window) {
        super(ErrorCategory.RULE_VIOLATION, "REVERSAL_WINDOW_CLOSED",
                "Transfer " + transferId + " was posted more than " + window.toDays()
                        + " days ago and can no longer be reversed");
    }
}
