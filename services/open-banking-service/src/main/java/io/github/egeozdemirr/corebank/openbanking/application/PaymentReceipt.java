package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import java.util.Objects;

/**
 * The payment a request is answered with.
 *
 * @param created false when an earlier request with the same Idempotency-Key created it
 */
public record PaymentReceipt(Payment payment, boolean created) {

    public PaymentReceipt {
        Objects.requireNonNull(payment, "payment");
    }
}
