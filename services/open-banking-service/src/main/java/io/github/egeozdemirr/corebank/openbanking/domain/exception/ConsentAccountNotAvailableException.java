package io.github.egeozdemirr.corebank.openbanking.domain.exception;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import java.io.Serial;

/**
 * A consent names an account that is not the authorising customer's, does not exist, or is closed, so the customer
 * cannot authorise it. The message does not say which of these applies, nor which account.
 */
public final class ConsentAccountNotAvailableException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ConsentAccountNotAvailableException(ConsentId id) {
        super(ErrorCategory.CONFLICT, "CONSENT_ACCOUNT_NOT_AVAILABLE",
                "Consent " + id + " names an account that is not an open account of the customer");
    }
}
