package io.github.egeozdemirr.corebank.openbanking.domain.event;

import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentRequest;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.TransferId;
import java.time.Instant;
import java.util.Objects;

/**
 * An authorised payment became a transfer in transfer-service (ADR-0026). Published with identifiers only: the amount
 * and the payee are in the transfer's own events.
 */
public record PaymentInitiated(PaymentId paymentId, PaymentRequest request, TransferId transferId,
                               Instant initiatedAt) {

    public PaymentInitiated {
        Objects.requireNonNull(paymentId, "paymentId");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(initiatedAt, "initiatedAt");
    }
}
