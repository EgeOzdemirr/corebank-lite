package io.github.egeozdemirr.corebank.openbanking.domain.payment;

import java.time.Instant;
import java.util.Objects;

/**
 * Where a stored payment stands.
 *
 * @param status    its status
 * @param changedAt when it got that status
 * @param version   the stored version it was read at; the store refuses an update based on an older one
 */
public record PaymentState(PaymentStatus status, Instant changedAt, long version) {

    public PaymentState {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(changedAt, "changedAt");
    }
}
