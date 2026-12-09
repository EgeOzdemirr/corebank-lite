package io.github.egeozdemirr.corebank.openbanking.domain.exception;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import java.io.Serial;

/**
 * No such consent, or one the caller may not see: another customer's or another third party's. Both answer the same,
 * so nobody learns which consents exist.
 */
public final class ConsentNotFoundException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ConsentNotFoundException(ConsentId id) {
        super(ErrorCategory.NOT_FOUND, "CONSENT_NOT_FOUND", "Consent " + id + " not found");
    }
}
