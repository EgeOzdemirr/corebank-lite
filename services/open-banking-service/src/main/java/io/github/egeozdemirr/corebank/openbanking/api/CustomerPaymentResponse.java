package io.github.egeozdemirr.corebank.openbanking.api;

import io.github.egeozdemirr.corebank.openbanking.domain.payment.FailureReason;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentRequest;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentStatus;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.TransferId;
import java.time.Instant;
import java.util.UUID;

/**
 * A payment as its customer sees it before answering: who asks, from which account, how much and to whom (ADR-0026).
 * The payee's IBAN and name are null once the payment is final; the transfer keeps them.
 */
public record CustomerPaymentResponse(UUID id, String tppClientId, UUID consentId, UUID debtorAccountId,
                                      AmountResponse amount, String creditorIban, String creditorName,
                                      PaymentStatus status, Instant receivedAt, Instant authorisationDeadline,
                                      Instant statusChangedAt, String failureReason, UUID transferId) {

    static CustomerPaymentResponse from(Payment payment) {
        PaymentRequest request = payment.request();
        return new CustomerPaymentResponse(payment.id().value(), request.tppClientId().value(),
                request.consentId().value(), request.debtorAccountId().value(), AmountResponse.from(request.amount()),
                payment.progress().creditor().map(creditor -> creditor.iban().value()).orElse(null),
                payment.progress().creditor().map(creditor -> creditor.name().value()).orElse(null), payment.status(),
                payment.receivedAt(), payment.authorisationDeadline(), payment.statusChangedAt(),
                payment.progress().failureReason().map(FailureReason::code).orElse(null),
                payment.progress().transferId().map(TransferId::value).orElse(null));
    }
}
