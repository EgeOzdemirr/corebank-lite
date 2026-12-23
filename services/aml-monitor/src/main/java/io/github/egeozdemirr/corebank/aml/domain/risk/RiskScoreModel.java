package io.github.egeozdemirr.corebank.aml.domain.risk;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.Objects;

/**
 * How alerts make a customer's risk score (ADR-0028, decision K20): each alert adds its rule version's weight, halved
 * every half-life since it was detected. A version is fixed once registered; a changed half-life, or a changed choice
 * of the alerts that count, is a new version.
 *
 * @param version the model's version, positive
 * @param halfLife how long an alert takes to count half as much; positive, in whole seconds
 */
public record RiskScoreModel(int version, Duration halfLife) {

    /** Six places: an alert of weight 1 keeps a visible share for twenty half-lives. */
    public static final int DECAY_SCALE = 6;
    private static final int FIRST_VERSION = 1;
    private static final int HALVING = 2;

    public RiskScoreModel {
        Objects.requireNonNull(halfLife, "halfLife");
        if (version < FIRST_VERSION) {
            throw new IllegalArgumentException("a risk score model version is a positive number");
        }
        if (halfLife.isNegative() || halfLife.isZero()) {
            throw new IllegalArgumentException("a risk score model's half-life is positive");
        }
        if (halfLife.getNano() != 0) {
            throw new IllegalArgumentException("a risk score model's half-life is whole seconds");
        }
    }

    /**
     * The share of its weight an alert still counts after the given time: 1 when it is new, one half after a
     * half-life. An alert detected after the time asked about (its window ends in the future) counts in full.
     * StrictMath gives the same digits on every platform, so a score can be recomputed exactly.
     */
    public BigDecimal decayAfter(Duration age) {
        if (age.isNegative() || age.isZero()) {
            return BigDecimal.ONE.setScale(DECAY_SCALE, RoundingMode.HALF_EVEN);
        }
        return BigDecimal.valueOf(StrictMath.pow(HALVING, -(age.toMillis() / (double) halfLife.toMillis())))
                .setScale(DECAY_SCALE, RoundingMode.HALF_EVEN);
    }
}
