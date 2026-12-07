package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalReason;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.Objects;

/** A member of staff with TRANSFER_REVERSE asks to reverse a posted transfer (ADR-0016). */
public record RequestReversalCommand(TransferId transferId, ReversalReason reason, UserId requester,
                                     IdempotencyKey idempotencyKey) {

    public RequestReversalCommand {
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(requester, "requester");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
    }
}
