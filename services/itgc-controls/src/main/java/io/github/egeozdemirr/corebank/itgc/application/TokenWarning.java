package io.github.egeozdemirr.corebank.itgc.application;

import java.time.Duration;
import java.util.Objects;

/** How long before a source's token expires its replacement is asked for. */
public record TokenWarning(Duration before) {

    public TokenWarning {
        Objects.requireNonNull(before, "before");
        if (!before.isPositive()) {
            throw new IllegalArgumentException("a warning comes before the token expires: " + before);
        }
    }
}
