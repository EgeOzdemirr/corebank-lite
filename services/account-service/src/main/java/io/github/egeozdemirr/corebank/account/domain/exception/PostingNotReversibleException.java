package io.github.egeozdemirr.corebank.account.domain.exception;

import io.github.egeozdemirr.corebank.account.domain.ledger.PostingId;
import io.github.egeozdemirr.corebank.account.domain.ledger.PostingType;
import java.io.Serial;

/** Only a transfer can be reversed; an opening deposit or a reversal cannot. */
public final class PostingNotReversibleException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public PostingNotReversibleException(PostingId postingId, PostingType type) {
        super(ErrorCategory.RULE_VIOLATION, "POSTING_NOT_REVERSIBLE",
                "Posting " + postingId + " of type " + type + " cannot be reversed");
    }
}
