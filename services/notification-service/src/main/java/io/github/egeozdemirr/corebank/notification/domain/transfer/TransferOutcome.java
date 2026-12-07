package io.github.egeozdemirr.corebank.notification.domain.transfer;

import java.util.Objects;
import java.util.UUID;

/**
 * The end of a transfer as notification-service sees it, read from a {@code TransferPosted}, {@code TransferFailed} or
 * {@code TransferReversed} event. It deliberately has no beneficiary name, no full IBAN and nothing of why a transfer
 * was reversed: what it does not hold, it cannot leak.
 */
public record TransferOutcome(UUID eventId, TransferId transferId, Party source, Party target, Money amount,
                              Outcome outcome) {

    public TransferOutcome {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(outcome, "outcome");
    }
}
