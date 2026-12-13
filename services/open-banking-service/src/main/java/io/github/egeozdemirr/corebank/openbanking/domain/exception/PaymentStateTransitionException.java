package io.github.egeozdemirr.corebank.openbanking.domain.exception;

import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentStatus;
import java.io.Serial;

/** A change the payment's state does not allow, such as authorising an expired payment. */
public final class PaymentStateTransitionException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public PaymentStateTransitionException(PaymentStatus from, PaymentStatus to) {
        super(ErrorCategory.CONFLICT, "PAYMENT_STATE_CONFLICT", "A " + from + " payment cannot become " + to);
    }

    public PaymentStateTransitionException(PaymentStatus from, PaymentStatus to, String reason) {
        super(ErrorCategory.CONFLICT, "PAYMENT_STATE_CONFLICT",
                "A " + from + " payment cannot become " + to + ": " + reason);
    }
}
