package io.github.egeozdemirr.corebank.transfer.application;

import java.time.Duration;
import java.util.Objects;

/** Wait before the next recovery attempt: {@code initial}, then multiplied after every attempt, at most {@code max}. */
public record RecoveryBackoff(Duration initial, int multiplier, Duration max) {

    public RecoveryBackoff {
        Objects.requireNonNull(initial, "initial");
        Objects.requireNonNull(max, "max");
        if (initial.isNegative() || initial.isZero() || multiplier <= 0 || max.compareTo(initial) < 0) {
            throw new IllegalArgumentException("Backoff needs 0 < initial <= max and a positive multiplier");
        }
    }

    /** The wait after {@code attempts} attempts (counted from 1). */
    public Duration delayAfter(int attempts) {
        if (attempts <= 0) {
            throw new IllegalArgumentException("attempts must be positive: " + attempts);
        }
        Duration delay = initial;
        for (int step = 1; step < attempts && delay.compareTo(max) < 0; step++) {
            delay = delay.multipliedBy(multiplier);
        }
        return delay.compareTo(max) < 0 ? delay : max;
    }
}
