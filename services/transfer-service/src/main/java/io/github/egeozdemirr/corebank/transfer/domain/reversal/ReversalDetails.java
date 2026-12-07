package io.github.egeozdemirr.corebank.transfer.domain.reversal;

import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferOrder;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.Objects;
import java.util.Optional;

/**
 * What every reversal event carries, as the published contract does: the reversed transfer's order with its own
 * maker and checker, and the reversal's id, reason and maker-checker pair. P4 needs both pairs to check segregation
 * of duties across a payment and its undoing.
 *
 * @param originalChecker the checker of the reversed transfer; empty below the approval threshold
 * @param checker         the reversal's checker; empty until someone decided
 */
public record ReversalDetails(ReversalId reversalId, TransferId transferId, TransferOrder order,
                              Optional<UserId> originalChecker, ReversalReason reason, UserId requester,
                              Optional<UserId> checker) {

    public ReversalDetails {
        Objects.requireNonNull(reversalId, "reversalId");
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(order, "order");
        Objects.requireNonNull(originalChecker, "originalChecker");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(requester, "requester");
        Objects.requireNonNull(checker, "checker");
    }
}
