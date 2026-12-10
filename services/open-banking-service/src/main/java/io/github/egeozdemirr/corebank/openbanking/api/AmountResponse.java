package io.github.egeozdemirr.corebank.openbanking.api;

import io.github.egeozdemirr.corebank.openbanking.application.Amount;

/** An amount as a decimal string with two fraction digits and its currency, never a JSON number. */
public record AmountResponse(String amount, String currency) {

    static AmountResponse from(Amount amount) {
        return new AmountResponse(amount.value().toPlainString(), amount.currency().getCurrencyCode());
    }
}
