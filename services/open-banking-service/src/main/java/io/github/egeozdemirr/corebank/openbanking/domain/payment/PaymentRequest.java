package io.github.egeozdemirr.corebank.openbanking.domain.payment;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import java.util.Objects;

/**
 * What a third party asked for, apart from the payee: under which key and consent, from which of the consent's
 * customer's accounts, and how much. Never changes and never erased.
 */
public record PaymentRequest(TppClientId tppClientId, PaymentIdempotencyKey idempotencyKey, ConsentId consentId,
                             CustomerId customerId, AccountId debtorAccountId, PaymentAmount amount) {

    public PaymentRequest {
        Objects.requireNonNull(tppClientId, "tppClientId");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(consentId, "consentId");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(debtorAccountId, "debtorAccountId");
        Objects.requireNonNull(amount, "amount");
    }
}
