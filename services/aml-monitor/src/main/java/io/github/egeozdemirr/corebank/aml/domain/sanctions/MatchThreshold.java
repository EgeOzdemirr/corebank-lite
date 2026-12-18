package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * The similarity from which a name is taken to be a listed name (ADR-0031): a versioned rule parameter, chosen from
 * the precision and recall curve of the labelled name variants, never a number in code.
 */
public record MatchThreshold(BigDecimal value) {

    public MatchThreshold {
        Objects.requireNonNull(value, "value");
        if (value.signum() <= 0 || value.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("A match threshold is above 0 and at most 1");
        }
    }

    @Override
    public String toString() {
        return value.toPlainString();
    }
}
