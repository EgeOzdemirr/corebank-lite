package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.Objects;

/** A checker approves or rejects a reversal of the transfer in the path. */
public record ReversalDecisionCommand(TransferId transferId, ReversalId reversalId, UserId checker) {

    public ReversalDecisionCommand {
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(reversalId, "reversalId");
        Objects.requireNonNull(checker, "checker");
    }
}
