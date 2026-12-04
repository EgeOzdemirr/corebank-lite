package io.github.egeozdemirr.corebank.account.application;

import io.github.egeozdemirr.corebank.account.domain.ledger.PostingId;
import java.time.Instant;
import java.util.Objects;

/** {@code alreadyPosted} is true when an earlier request with the same reversal id recorded the reversal. */
public record ReverseTransferResult(PostingId reversalPostingId, PostingId originalPostingId, Instant postedAt,
                                    boolean alreadyPosted) {

    public ReverseTransferResult {
        Objects.requireNonNull(reversalPostingId, "reversalPostingId");
        Objects.requireNonNull(originalPostingId, "originalPostingId");
        Objects.requireNonNull(postedAt, "postedAt");
    }
}
