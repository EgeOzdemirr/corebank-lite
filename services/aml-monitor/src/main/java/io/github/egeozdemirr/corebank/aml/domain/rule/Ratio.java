package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/** A share between 0 and 1 with three decimals, such as the band of R01 or the outgoing share of R02. */
public record Ratio(BigDecimal value) {

    private static final int SCALE = 3;

    public Ratio {
        Objects.requireNonNull(value, "value");
        value = value.setScale(SCALE, RoundingMode.HALF_EVEN);
        if (value.signum() < 0 || value.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("a ratio lies between 0 and 1");
        }
    }

    public boolean isBelow(Ratio other) {
        return value.compareTo(other.value) < 0;
    }

    @Override
    public String toString() {
        return value.toPlainString();
    }
}
