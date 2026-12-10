package io.github.egeozdemirr.corebank.openbanking.domain.exception;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import java.io.Serial;

/**
 * The consent is not authorised, or its validity has ended: nothing may be read under it (ADR-0026). A consent past
 * its validity is refused before the expiry job has closed it.
 */
public final class ConsentNotValidException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ConsentNotValidException(ConsentId id) {
        super(ErrorCategory.FORBIDDEN, "CONSENT_NOT_VALID", "Consent " + id + " is not authorised and valid now");
    }
}
