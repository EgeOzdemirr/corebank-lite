package io.github.egeozdemirr.corebank.openbanking.domain.exception;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import java.io.Serial;

/**
 * The debtor account is not one the consent covers, or account-service no longer reports it as an open account of the
 * customer, so no payment may be made from it. The message does not say which, nor which account.
 */
public final class PaymentAccountNotAvailableException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public PaymentAccountNotAvailableException(ConsentId consent) {
        super(ErrorCategory.CONFLICT, "PAYMENT_ACCOUNT_NOT_AVAILABLE",
                "The debtor account is not an open account of the customer under consent " + consent);
    }
}
