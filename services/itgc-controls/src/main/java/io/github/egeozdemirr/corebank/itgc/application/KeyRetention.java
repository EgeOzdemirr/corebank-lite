package io.github.egeozdemirr.corebank.itgc.application;

import java.time.Duration;
import java.time.Instant;

/** How long a pack's key is kept, from the moment the pack was made. */
public record KeyRetention(Duration period) {

    public KeyRetention {
        if (!period.isPositive()) {
            throw new IllegalArgumentException("the keys' retention period must be positive: " + period);
        }
    }

    /** The key of a pack made then or earlier is due. */
    Instant dueUntil(Instant now) {
        return now.minus(period);
    }
}
