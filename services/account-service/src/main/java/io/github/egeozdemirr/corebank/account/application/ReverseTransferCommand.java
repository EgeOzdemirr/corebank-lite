package io.github.egeozdemirr.corebank.account.application;

import io.github.egeozdemirr.corebank.account.domain.ledger.PostingId;
import java.util.Objects;

/** Moves a transfer posting's money back; {@code reversalPostingId} makes the request idempotent. */
public record ReverseTransferCommand(PostingId reversalPostingId, PostingId originalPostingId) {

    public ReverseTransferCommand {
        Objects.requireNonNull(reversalPostingId, "reversalPostingId");
        Objects.requireNonNull(originalPostingId, "originalPostingId");
    }
}
