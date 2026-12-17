package io.github.egeozdemirr.corebank.generator.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Objects;

/** A positive amount of one currency, scale 2, rounded half even. */
public record Money(BigDecimal amount, Currency currency) {

    private static final int SCALE = 2;

    public Money {
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("An amount must be positive");
        }
        amount = amount.setScale(SCALE, RoundingMode.HALF_EVEN);
    }

    /** This amount times the ratio, for example 0.95 for 95 per cent of it. */
    public Money times(BigDecimal ratio) {
        return new Money(amount.multiply(ratio), currency);
    }

    public boolean isGreaterThan(BigDecimal other) {
        return amount.compareTo(other) > 0;
    }

    /** The amount as the contracts write it: a plain decimal string with two fraction digits. */
    public String plainAmount() {
        return amount.toPlainString();
    }
}
