package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Creditor;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentAmount;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentIdempotencyKey;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentRequest;
import java.util.Objects;

/**
 * A third party's payment request. The third party comes from its token; the customer is the consent's, never named
 * by the third party.
 */
public record RequestPaymentCommand(TppClientId tpp, PaymentIdempotencyKey idempotencyKey, ConsentId consentId,
                                    AccountId debtorAccountId, Creditor creditor, PaymentAmount amount) {

    public RequestPaymentCommand {
        Objects.requireNonNull(tpp, "tpp");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(consentId, "consentId");
        Objects.requireNonNull(debtorAccountId, "debtorAccountId");
        Objects.requireNonNull(creditor, "creditor");
        Objects.requireNonNull(amount, "amount");
    }

    PaymentRequest toRequest(CustomerId customer) {
        return new PaymentRequest(tpp, idempotencyKey, consentId, customer, debtorAccountId, amount);
    }
}
