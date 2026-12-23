package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import java.math.BigDecimal;

/** An amount and its currency. */
public record MoneyResponse(BigDecimal amount, String currency) {

    static MoneyResponse from(Money money) {
        return new MoneyResponse(money.amount(), money.currency().getCurrencyCode());
    }
}
