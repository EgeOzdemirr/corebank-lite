package io.github.egeozdemirr.corebank.transfer.application;

import java.io.Serial;

/**
 * Raised by {@code TransferWriter.add} and {@code ReversalWriter.add} when the user already created a transfer or a
 * reversal with this idempotency key: the database's second line of defence behind the idempotency store (ADR-0006).
 */
public final class DuplicateIdempotencyKeyException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public DuplicateIdempotencyKeyException(Throwable cause) {
        super("The user already used this idempotency key", cause);
    }
}
