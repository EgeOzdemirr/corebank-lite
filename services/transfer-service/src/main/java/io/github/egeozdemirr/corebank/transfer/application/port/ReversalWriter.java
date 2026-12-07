package io.github.egeozdemirr.corebank.transfer.application.port;

import io.github.egeozdemirr.corebank.transfer.application.IdempotencyKey;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;

/** Stores reversals. {@link #update} must fail if another transaction changed the reversal first (optimistic lock). */
public interface ReversalWriter {

    /**
     * Throws {@code DuplicateIdempotencyKeyException} if the requester already used {@code idempotencyKey} for a
     * reversal, and {@code ReversalAlreadyActiveException} if the transfer already has an active reversal.
     */
    void add(TransferReversal reversal, IdempotencyKey idempotencyKey);

    void update(TransferReversal reversal);
}
