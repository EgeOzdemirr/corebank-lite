package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ErrorCategory;
import java.io.Serial;

/**
 * transfer-service gave no definite answer: it may or may not have created the transfer. The same question may be
 * asked again; an authorised payment stays AUTHORISING until the answer is known.
 */
public final class TransferServiceUnavailableException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public TransferServiceUnavailableException(Throwable cause) {
        super(ErrorCategory.UNAVAILABLE, "TRANSFER_SERVICE_UNAVAILABLE", "The transfer cannot be reached right now");
        initCause(cause);
    }
}
