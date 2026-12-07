package io.github.egeozdemirr.corebank.transfer.application.port;

import io.github.egeozdemirr.corebank.transfer.application.IdempotencyKey;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.Optional;

public interface ReversalReader {

    Optional<TransferReversal> findById(ReversalId reversalId);

    Optional<TransferReversal> findByIdempotencyKey(UserId requester, IdempotencyKey idempotencyKey);

    /** Whether the transfer has a reversal that is PENDING_APPROVAL or APPROVED. */
    boolean hasActiveReversal(TransferId transferId);
}
