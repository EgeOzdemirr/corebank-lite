package io.github.egeozdemirr.corebank.openbanking.api;

import io.github.egeozdemirr.corebank.openbanking.application.PaymentView;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.FailureReason;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentRequest;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentStatus;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.TransferId;
import java.time.Instant;
import java.util.UUID;

/**
 * A payment as its third party follows it: no payee (the third party sent it and needs it back from nobody), the
 * payment's status with transfer-service's refusal code if it FAILED, and once AUTHORISED the transfer as
 * transfer-service reports it now.
 */
public record TppPaymentResponse(UUID id, UUID consentId, UUID debtorAccountId, AmountResponse amount,
                                 PaymentStatus status, Instant receivedAt, Instant authorisationDeadline,
                                 Instant statusChangedAt, String failureReason, UUID transferId,
                                 TransferResponse transfer) {

    static TppPaymentResponse from(Payment payment) {
        return from(payment, null);
    }

    static TppPaymentResponse from(PaymentView view) {
        return from(view.payment(), view.transferState().map(TransferResponse::from).orElse(null));
    }

    private static TppPaymentResponse from(Payment payment, TransferResponse transfer) {
        PaymentRequest request = payment.request();
        return new TppPaymentResponse(payment.id().value(), request.consentId().value(),
                request.debtorAccountId().value(), AmountResponse.from(request.amount()), payment.status(),
                payment.receivedAt(), payment.authorisationDeadline(), payment.statusChangedAt(),
                payment.progress().failureReason().map(FailureReason::code).orElse(null),
                payment.progress().transferId().map(TransferId::value).orElse(null), transfer);
    }
}
