package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.application.port.TransferInitiation;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import org.springframework.stereotype.Service;

/**
 * A payment as its third party follows it (ADR-0026). The transfer's status is asked of transfer-service on every read,
 * never stored here: a checker's decision, the posting and a reversal happen there.
 */
@Service
public class PaymentStatusService {

    private final PaymentQueryService payments;
    private final TransferInitiation transfers;

    public PaymentStatusService(PaymentQueryService payments, TransferInitiation transfers) {
        this.payments = payments;
        this.transfers = transfers;
    }

    public PaymentView getForTpp(PaymentId id, TppClientId tpp) {
        Payment payment = payments.getForTpp(id, tpp);
        TransferState transfer = payment.progress().transferId().flatMap(transfers::stateOf).orElse(null);
        return new PaymentView(payment, transfer);
    }
}
