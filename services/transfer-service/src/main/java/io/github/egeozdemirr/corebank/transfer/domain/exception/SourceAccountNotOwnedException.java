package io.github.egeozdemirr.corebank.transfer.domain.exception;

import io.github.egeozdemirr.corebank.transfer.domain.account.AccountId;
import java.io.Serial;

/** A customer may move money only out of their own accounts (ADR-0012); nothing is recorded when this is refused. */
public final class SourceAccountNotOwnedException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public SourceAccountNotOwnedException(AccountId sourceAccountId) {
        super(ErrorCategory.FORBIDDEN, "SOURCE_ACCOUNT_NOT_OWNED",
                "Account " + sourceAccountId + " does not belong to the requesting customer");
    }
}
