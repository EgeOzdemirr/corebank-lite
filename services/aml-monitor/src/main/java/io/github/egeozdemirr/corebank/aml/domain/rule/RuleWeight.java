package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/** How much one alert of a rule adds to a customer's risk score; positive, two decimals. */
public record RuleWeight(BigDecimal value) {

    private static final int SCALE = 2;

    public RuleWeight {
        Objects.requireNonNull(value, "value");
        value = value.setScale(SCALE, RoundingMode.HALF_EVEN);
        if (value.signum() <= 0) {
            throw new IllegalArgumentException("a rule weight is positive");
        }
    }

    @Override
    public String toString() {
        return value.toPlainString();
    }
}
