package io.github.egeozdemirr.corebank.openbanking.domain.event;

import io.github.egeozdemirr.corebank.openbanking.domain.payment.FailureReason;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentRequest;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentStatus;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * A payment ended without a transfer (ADR-0026): rejected, expired, or refused by transfer-service. Published with
 * identifiers only.
 *
 * @param failureReason  transfer-service's code if the reason is FAILED, else {@code null}
 * @param previousStatus AUTHORISING if the customer had authorised it, else RECEIVED
 */
public record PaymentClosed(PaymentId paymentId, PaymentRequest request, PaymentStatus reason,
                            FailureReason failureReason, PaymentStatus previousStatus, Instant closedAt) {

    private static final Set<PaymentStatus> REASONS =
            Set.of(PaymentStatus.REJECTED, PaymentStatus.EXPIRED, PaymentStatus.FAILED);

    public PaymentClosed {
        Objects.requireNonNull(paymentId, "paymentId");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(closedAt, "closedAt");
        if (!REASONS.contains(reason) || previousStatus.isFinal()) {
            throw new IllegalArgumentException("A payment closes from an open status, without a transfer");
        }
        if ((failureReason != null) != (reason == PaymentStatus.FAILED)) {
            throw new IllegalArgumentException("Only a failed payment has a failure reason, and it always has one");
        }
    }

    public Optional<FailureReason> failure() {
        return Optional.ofNullable(failureReason);
    }
}
