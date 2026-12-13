package io.github.egeozdemirr.corebank.openbanking.domain.exception;

import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import java.io.Serial;

/** The payment changed between being read and being stored; the caller reads it again. */
public final class ConcurrentPaymentChangeException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ConcurrentPaymentChangeException(PaymentId id) {
        super(ErrorCategory.CONFLICT, "PAYMENT_CHANGED_CONCURRENTLY", "Payment " + id + " was changed meanwhile");
    }
}
