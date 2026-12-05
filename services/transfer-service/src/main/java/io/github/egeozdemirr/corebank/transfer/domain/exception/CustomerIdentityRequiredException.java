package io.github.egeozdemirr.corebank.transfer.domain.exception;

import java.io.Serial;

/**
 * Only a customer login creates transfers, and a login is a customer only with a {@code customer_id} (ADR-0012):
 * without one, ownership of the source account cannot be checked.
 */
public final class CustomerIdentityRequiredException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public CustomerIdentityRequiredException() {
        super(ErrorCategory.FORBIDDEN, "CUSTOMER_IDENTITY_REQUIRED",
                "Only a customer login can create a transfer");
    }
}
