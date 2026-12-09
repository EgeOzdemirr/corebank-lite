package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ErrorCategory;
import java.io.Serial;

/** account-service did not answer whose an account is; nothing was changed and the request may be repeated. */
public final class AccountDirectoryUnavailableException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public AccountDirectoryUnavailableException(Throwable cause) {
        super(ErrorCategory.UNAVAILABLE, "ACCOUNT_SERVICE_UNAVAILABLE", "The accounts cannot be checked right now");
        initCause(cause);
    }
}
