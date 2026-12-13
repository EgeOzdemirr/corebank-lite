package io.github.egeozdemirr.corebank.openbanking.domain.exception;

import java.io.Serial;

/** A payment request that can never be valid: an unusable amount, payee or Idempotency-Key. */
public final class InvalidPaymentException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public InvalidPaymentException(String message) {
        super(ErrorCategory.INVALID_INPUT, "INVALID_PAYMENT", message);
    }
}
