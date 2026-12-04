package io.github.egeozdemirr.corebank.account.domain.exception;

import io.github.egeozdemirr.corebank.account.domain.ledger.PostingId;
import java.io.Serial;

/** The posting was already reversed under another reversal id; a posting is reversed at most once. */
public final class PostingAlreadyReversedException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public PostingAlreadyReversedException(PostingId postingId) {
        super(ErrorCategory.CONFLICT, "POSTING_ALREADY_REVERSED",
                "Posting " + postingId + " was already reversed by another posting");
    }
}
