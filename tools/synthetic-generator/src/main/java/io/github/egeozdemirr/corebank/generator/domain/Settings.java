package io.github.egeozdemirr.corebank.generator.domain;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Objects;

/** Checks shared by the settings records: a setting that is missing or not positive stops the run before it starts. */
public final class Settings {

    private Settings() {
    }

    public static int positive(int value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }

    public static int notNegative(int value, String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
        return value;
    }

    public static Duration positive(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }

    public static BigDecimal positive(BigDecimal value, String name) {
        Objects.requireNonNull(value, name);
        if (value.signum() <= 0) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }

    /** A range whose lower end is positive and not above its upper end. */
    public static void range(BigDecimal from, BigDecimal to, String name) {
        positive(from, name + " (from)");
        positive(to, name + " (to)");
        if (from.compareTo(to) > 0) {
            throw new IllegalArgumentException(name + ": from must not be above to");
        }
    }

    /** A ratio range within (0, 1]. */
    public static void ratioRange(BigDecimal from, BigDecimal to, String name) {
        range(from, to, name);
        if (to.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException(name + " must not be above 1");
        }
    }
}
