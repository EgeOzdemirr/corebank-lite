package io.github.egeozdemirr.corebank.aml.domain.risk;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * One line of a risk score's breakdown (K20): which alert added how much, and why that much: its weight and the share
 * of it the alert's age leaves.
 *
 * @param alert the alert and its rule version's weight
 * @param decay the share of the weight it still counts, between 0 and 1
 * @param contribution weight times decay, four places
 */
public record RiskContribution(ScoredAlert alert, BigDecimal decay, BigDecimal contribution) {

    public static final int SCALE = 4;

    public RiskContribution {
        Objects.requireNonNull(alert, "alert");
        Objects.requireNonNull(decay, "decay");
        Objects.requireNonNull(contribution, "contribution");
    }

    static RiskContribution of(ScoredAlert alert, BigDecimal decay) {
        return new RiskContribution(alert, decay,
                alert.weight().value().multiply(decay).setScale(SCALE, RoundingMode.HALF_EVEN));
    }
}
