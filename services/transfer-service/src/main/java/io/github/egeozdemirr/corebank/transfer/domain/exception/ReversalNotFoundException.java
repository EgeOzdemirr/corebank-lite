package io.github.egeozdemirr.corebank.transfer.domain.exception;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import java.io.Serial;

/** Unknown, not a reversal of the transfer in the path, or not visible to the requester (ADR-0016). */
public final class ReversalNotFoundException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ReversalNotFoundException(ReversalId reversalId) {
        super(ErrorCategory.NOT_FOUND, "REVERSAL_NOT_FOUND", "Reversal not found: " + reversalId);
    }
}
