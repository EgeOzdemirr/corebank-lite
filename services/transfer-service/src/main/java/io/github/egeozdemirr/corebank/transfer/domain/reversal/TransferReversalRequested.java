package io.github.egeozdemirr.corebank.transfer.domain.reversal;

import java.time.Instant;
import java.util.Objects;

/** A user with TRANSFER_REVERSE asked to reverse a posted transfer; nothing moves until a checker approves. */
public record TransferReversalRequested(ReversalDetails details, Instant requestedAt) implements ReversalEvent {

    public TransferReversalRequested {
        Objects.requireNonNull(details, "details");
        Objects.requireNonNull(requestedAt, "requestedAt");
    }

    @Override
    public Instant occurredAt() {
        return requestedAt;
    }
}
