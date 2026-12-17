package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.time.Duration;
import java.util.Objects;

/** Checks shared by the parameter value objects. */
final class Durations {

    private Durations() {
    }

    static Duration positive(Duration duration, String name) {
        Objects.requireNonNull(duration, name);
        if (duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException(name + " is positive");
        }
        return duration;
    }
}
