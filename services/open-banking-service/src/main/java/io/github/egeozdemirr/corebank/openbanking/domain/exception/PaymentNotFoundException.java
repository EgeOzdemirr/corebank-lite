package io.github.egeozdemirr.corebank.openbanking.domain.exception;

import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import java.io.Serial;

/**
 * No such payment, or one the caller may not see: another customer's or another third party's. Both answer the same,
 * so nobody learns which payments exist.
 */
public final class PaymentNotFoundException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public PaymentNotFoundException(PaymentId id) {
        super(ErrorCategory.NOT_FOUND, "PAYMENT_NOT_FOUND", "Payment " + id + " not found");
    }
}
