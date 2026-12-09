package io.github.egeozdemirr.corebank.openbanking.domain.exception;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentStatus;
import java.io.Serial;

/** A change the consent's state does not allow, such as authorising a revoked consent. */
public final class ConsentStateTransitionException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ConsentStateTransitionException(ConsentStatus from, ConsentStatus to) {
        super(ErrorCategory.CONFLICT, "CONSENT_STATE_CONFLICT", "A " + from + " consent cannot become " + to);
    }

    public ConsentStateTransitionException(ConsentStatus from, ConsentStatus to, String reason) {
        super(ErrorCategory.CONFLICT, "CONSENT_STATE_CONFLICT",
                "A " + from + " consent cannot become " + to + ": " + reason);
    }
}
