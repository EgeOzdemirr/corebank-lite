package io.github.egeozdemirr.corebank.itgc.domain.retention;

import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.retention.Retained.Decision;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * How long what is kept may and must be kept after the decision (ADR-0034), as the control was told, not as the
 * monitoring is configured: a wrong setting there is what this finds.
 *
 * @param record               case and dismissal records, the notes' keys, and the parties' unless the next applies
 * @param falsePositiveParties the parties' key of a case that ended as a false positive
 * @param grace                how much later than due a deletion may be
 */
public record RetentionPolicy(Duration record, Duration falsePositiveParties, Duration grace) {

    public RetentionPolicy {
        requirePositive(record, "record");
        requirePositive(falsePositiveParties, "falsePositiveParties");
        requirePositive(grace, "grace");
    }

    /** An outcome that is not on record keeps the parties' key for the longer period. */
    Instant dueAt(RetainedItem item, Decision decision) {
        boolean falsePositive = decision.outcome().filter(CaseOutcome.FALSE_POSITIVE::equals).isPresent();
        return decision.at().plus(item == RetainedItem.PARTIES_KEY && falsePositive ? falsePositiveParties : record);
    }

    private static void requirePositive(Duration period, String name) {
        Objects.requireNonNull(period, name);
        if (!period.isPositive()) {
            throw new IllegalArgumentException("the retention period " + name + " must be positive");
        }
    }
}
