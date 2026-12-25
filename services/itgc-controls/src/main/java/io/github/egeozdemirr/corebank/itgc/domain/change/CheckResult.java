package io.github.egeozdemirr.corebank.itgc.domain.change;

import java.time.Instant;
import java.util.Objects;

/** One finished attempt of a check on the commit that was merged. */
public record CheckResult(String check, boolean successful, Instant completedAt) {

    public CheckResult {
        Objects.requireNonNull(check, "check");
        Objects.requireNonNull(completedAt, "completedAt");
    }
}
