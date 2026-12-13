package io.github.egeozdemirr.corebank.openbanking.api;

import io.github.egeozdemirr.corebank.openbanking.application.Amount;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentAmount;

/** An amount as a decimal string with two fraction digits and its currency, never a JSON number. */
public record AmountResponse(String amount, String currency) {

    static AmountResponse from(Amount amount) {
        return new AmountResponse(amount.value().toPlainString(), amount.currency().getCurrencyCode());
    }

    static AmountResponse from(PaymentAmount amount) {
        return new AmountResponse(amount.value().toPlainString(), amount.currency().getCurrencyCode());
    }
}
