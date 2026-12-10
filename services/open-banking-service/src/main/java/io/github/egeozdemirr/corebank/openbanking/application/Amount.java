package io.github.egeozdemirr.corebank.openbanking.application;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Objects;

/** An amount as account-service reports it: two fraction digits and its currency, never a float. */
public record Amount(BigDecimal value, Currency currency) {

    public static final int SCALE = 2;

    public Amount {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(currency, "currency");
        if (value.scale() != SCALE) {
            throw new IllegalArgumentException("An amount has exactly " + SCALE + " fraction digits");
        }
    }
}
