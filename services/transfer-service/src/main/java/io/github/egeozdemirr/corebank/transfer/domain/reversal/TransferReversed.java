package io.github.egeozdemirr.corebank.transfer.domain.reversal;

import java.time.Instant;
import java.util.Objects;

/** The compensating posting is in the ledger: the full amount went back and the transfer is REVERSED. */
public record TransferReversed(ReversalDetails details, Instant reversedAt) implements ReversalEvent {

    public TransferReversed {
        Objects.requireNonNull(details, "details");
        Objects.requireNonNull(reversedAt, "reversedAt");
    }

    @Override
    public Instant occurredAt() {
        return reversedAt;
    }
}
