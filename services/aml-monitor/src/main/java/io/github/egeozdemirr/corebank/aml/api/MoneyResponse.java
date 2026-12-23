package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.rule.Money;

/** An amount and its currency. The amount is a string, so its places survive any JSON reader. */
public record MoneyResponse(String amount, String currency) {

    static MoneyResponse from(Money money) {
        return new MoneyResponse(money.amount().toPlainString(), money.currency().getCurrencyCode());
    }
}
