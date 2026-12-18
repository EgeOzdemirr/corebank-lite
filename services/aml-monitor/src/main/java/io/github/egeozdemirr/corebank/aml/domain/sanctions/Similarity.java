package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.Objects;

/** How alike two names are, from 0 (nothing alike) to 1 (the same), to four decimal places. */
public record Similarity(BigDecimal value) {

    public static final int SCALE = 4;
    public static final Similarity NONE = new Similarity(BigDecimal.ZERO);
    public static final Similarity SAME = new Similarity(BigDecimal.ONE);
    /** Least alike first. */
    public static final Comparator<Similarity> ORDER = Comparator.comparing(Similarity::value);

    public Similarity {
        Objects.requireNonNull(value, "value");
        value = value.setScale(SCALE, RoundingMode.HALF_EVEN);
        if (value.signum() < 0 || value.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("A similarity is between 0 and 1");
        }
    }

    public boolean reaches(MatchThreshold threshold) {
        return value.compareTo(threshold.value()) >= 0;
    }

    @Override
    public String toString() {
        return value.toPlainString();
    }
}
