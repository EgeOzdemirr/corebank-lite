package io.github.egeozdemirr.corebank.account.domain.exception;

import io.github.egeozdemirr.corebank.account.domain.ledger.PostingId;
import java.io.Serial;

/** No posting with this id exists; nothing can be reversed. */
public final class PostingNotFoundException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public PostingNotFoundException(PostingId postingId) {
        super(ErrorCategory.NOT_FOUND, "POSTING_NOT_FOUND", "Posting " + postingId + " not found");
    }
}
