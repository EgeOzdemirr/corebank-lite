package io.github.egeozdemirr.corebank.openbanking.domain.exception;

import java.io.Serial;

/** The third party sent an Idempotency-Key it used for another payment; nothing was created. */
public final class IdempotencyKeyReusedException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public IdempotencyKeyReusedException() {
        super(ErrorCategory.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                "This Idempotency-Key was used for a different payment");
    }
}
