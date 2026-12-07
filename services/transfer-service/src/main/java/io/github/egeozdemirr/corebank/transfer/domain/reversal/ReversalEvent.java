package io.github.egeozdemirr.corebank.transfer.domain.reversal;

import java.time.Instant;

/**
 * Something that happened to a reversal (ADR-0016). Kept apart from the transfer's own events: a reversal has its
 * own lifecycle and contracts, and the transfer only moves to REVERSED when the reversal is posted.
 */
public sealed interface ReversalEvent
        permits TransferReversalRequested, TransferReversalApproved, TransferReversalRejected, TransferReversed {

    ReversalDetails details();

    Instant occurredAt();
}
