package io.github.egeozdemirr.corebank.openbanking.domain.exception;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import java.io.Serial;

/** The consent changed between being read and being stored; the caller reads it again. */
public final class ConcurrentConsentChangeException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ConcurrentConsentChangeException(ConsentId id) {
        super(ErrorCategory.CONFLICT, "CONSENT_CHANGED_CONCURRENTLY", "Consent " + id + " was changed meanwhile");
    }
}
