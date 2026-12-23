package io.github.egeozdemirr.corebank.aml.domain.casework;

import java.time.Duration;
import java.util.Objects;

/**
 * How long a transfer's parties are kept once every alert on it is decided (ADR-0030, K6). A dismissed alert counts as
 * a false positive. The periods come from configuration, pending legal confirmation.
 */
public record PartyRetention(Duration falsePositive, Duration truePositive) {

    public PartyRetention {
        Objects.requireNonNull(falsePositive, "falsePositive");
        Objects.requireNonNull(truePositive, "truePositive");
        if (!falsePositive.isPositive() || truePositive.compareTo(falsePositive) < 0) {
            throw new IllegalArgumentException(
                    "parties are kept for some time, and those of a true positive at least as long as the others");
        }
    }

    public Duration after(ClosureOutcome outcome) {
        return switch (outcome) {
            case FALSE_POSITIVE -> falsePositive;
            case TRUE_POSITIVE_NO_REPORT, STR_DRAFTED -> truePositive;
        };
    }
}
