package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.payment.FailureReason;
import java.util.Objects;
import java.util.Optional;

/**
 * A payment's transfer as transfer-service reports it at the moment of asking; never stored.
 *
 * @param failureReason transfer-service's code when the transfer FAILED, else {@code null}
 */
public record TransferState(TransferStatus status, FailureReason failureReason) {

    public TransferState {
        Objects.requireNonNull(status, "status");
    }

    public Optional<FailureReason> failure() {
        return Optional.ofNullable(failureReason);
    }
}
