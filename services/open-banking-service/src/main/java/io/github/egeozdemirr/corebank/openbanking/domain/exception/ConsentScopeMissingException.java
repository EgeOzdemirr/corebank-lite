package io.github.egeozdemirr.corebank.openbanking.domain.exception;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import java.io.Serial;

/**
 * The consent exists and is the caller's, but it does not include the scope of the request (ADR-0026).
 */
public final class ConsentScopeMissingException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ConsentScopeMissingException(ConsentId id) {
        super(ErrorCategory.FORBIDDEN, "CONSENT_SCOPE_MISSING", "Consent " + id + " does not include this scope");
    }
}
