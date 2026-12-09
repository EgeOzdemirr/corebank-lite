package io.github.egeozdemirr.corebank.openbanking.domain.exception;

import java.io.Serial;

/** A consent request that can never be valid: no scope, no account, or a validity outside the allowed range. */
public final class InvalidConsentException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public InvalidConsentException(String message) {
        super(ErrorCategory.INVALID_INPUT, "INVALID_CONSENT", message);
    }
}
