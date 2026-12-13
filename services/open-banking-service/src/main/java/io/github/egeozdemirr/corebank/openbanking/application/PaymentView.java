package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import java.util.Objects;
import java.util.Optional;

/**
 * A payment as its third party follows it: the payment, and its transfer as transfer-service reports it now.
 *
 * @param transfer {@code null} until the payment is AUTHORISED
 */
public record PaymentView(Payment payment, TransferState transfer) {

    public PaymentView {
        Objects.requireNonNull(payment, "payment");
    }

    public Optional<TransferState> transferState() {
        return Optional.ofNullable(transfer);
    }
}
