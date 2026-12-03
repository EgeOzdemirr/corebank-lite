package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.io.Serial;
import java.util.Objects;

/** The request was not processed because the maker's key already created {@code existingTransfer} (HTTP 409). */
public final class IdempotencyKeyAlreadyUsedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final transient TransferId existingTransfer;

    public IdempotencyKeyAlreadyUsedException(TransferId existingTransfer, Throwable cause) {
        super("This Idempotency-Key already created transfer " + existingTransfer, cause);
        this.existingTransfer = Objects.requireNonNull(existingTransfer, "existingTransfer");
    }

    public TransferId existingTransfer() {
        return existingTransfer;
    }
}
