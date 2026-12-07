package io.github.egeozdemirr.corebank.transfer.domain.reversal;

import java.time.Instant;
import java.util.Objects;

/**
 * The reversal ended without moving money: a checker rejected it, or the ledger definitely refused the compensating
 * posting. The transfer stays POSTED.
 */
public record TransferReversalRejected(ReversalDetails details, ReversalRejection rejection, Instant rejectedAt)
        implements ReversalEvent {

    public TransferReversalRejected {
        Objects.requireNonNull(details, "details");
        Objects.requireNonNull(rejection, "rejection");
        Objects.requireNonNull(rejectedAt, "rejectedAt");
    }

    @Override
    public Instant occurredAt() {
        return rejectedAt;
    }
}
