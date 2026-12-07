package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.io.Serial;
import java.util.Objects;

/**
 * The request was not processed because the requester's key already created {@code existingReversal} (HTTP 409),
 * found by the database's guard after the idempotency store was bypassed.
 */
public final class ReversalIdempotencyKeyAlreadyUsedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final transient TransferId transferId;
    private final transient ReversalId existingReversal;

    public ReversalIdempotencyKeyAlreadyUsedException(TransferId transferId, ReversalId existingReversal,
                                                      Throwable cause) {
        super("This Idempotency-Key already created reversal " + existingReversal, cause);
        this.transferId = Objects.requireNonNull(transferId, "transferId");
        this.existingReversal = Objects.requireNonNull(existingReversal, "existingReversal");
    }

    /** The transfer the existing reversal belongs to, which may differ from the one in the repeated request. */
    public TransferId transferId() {
        return transferId;
    }

    public ReversalId existingReversal() {
        return existingReversal;
    }
}
