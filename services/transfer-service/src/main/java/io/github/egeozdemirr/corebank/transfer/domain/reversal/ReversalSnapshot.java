package io.github.egeozdemirr.corebank.transfer.domain.reversal;

import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferOrder;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.Objects;

/**
 * Everything persistence needs to rebuild a {@link TransferReversal}. {@code originalChecker} is null when the
 * reversed transfer was approved automatically; {@code checker} is null until someone decided; {@code rejection} is
 * null unless the reversal was rejected.
 */
public record ReversalSnapshot(
        ReversalId id,
        TransferId transferId,
        TransferOrder order,
        UserId originalChecker,
        ReversalReason reason,
        UserId requester,
        ReversalStatus status,
        UserId checker,
        ReversalTimeline timeline,
        ReversalRejection rejection) {

    public ReversalSnapshot {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(order, "order");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(requester, "requester");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(timeline, "timeline");
    }
}
