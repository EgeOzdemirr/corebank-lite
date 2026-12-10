package io.github.egeozdemirr.corebank.openbanking.domain.exception;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import java.io.Serial;

/**
 * The account is not one of the consent's, so it does not exist for this consent: nobody learns of other accounts.
 */
public final class AccountNotInConsentException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public AccountNotInConsentException(ConsentId id) {
        super(ErrorCategory.NOT_FOUND, "ACCOUNT_NOT_FOUND", "Consent " + id + " does not cover this account");
    }
}
