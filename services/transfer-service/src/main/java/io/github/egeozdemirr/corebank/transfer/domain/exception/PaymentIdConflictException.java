package io.github.egeozdemirr.corebank.transfer.domain.exception;

import java.io.Serial;

/**
 * The payment id already created a transfer with different content: the relaying service sent two payments under
 * one id. Nothing is created; the caller's bug must not turn into a second payment or hide the first one.
 */
public final class PaymentIdConflictException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public PaymentIdConflictException() {
        super(ErrorCategory.CONFLICT, "PAYMENT_ID_CONFLICT",
                "This payment id already created a transfer for a different payment");
    }
}
