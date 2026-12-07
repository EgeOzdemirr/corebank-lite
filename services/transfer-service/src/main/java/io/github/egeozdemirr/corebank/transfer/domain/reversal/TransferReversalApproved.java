package io.github.egeozdemirr.corebank.transfer.domain.reversal;

import java.time.Instant;
import java.util.Objects;

/** A checker approved the reversal; the compensating posting follows. */
public record TransferReversalApproved(ReversalDetails details, Instant approvedAt) implements ReversalEvent {

    public TransferReversalApproved {
        Objects.requireNonNull(details, "details");
        Objects.requireNonNull(approvedAt, "approvedAt");
    }

    @Override
    public Instant occurredAt() {
        return approvedAt;
    }
}
