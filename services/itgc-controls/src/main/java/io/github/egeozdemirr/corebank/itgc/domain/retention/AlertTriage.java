package io.github.egeozdemirr.corebank.itgc.domain.retention;

import io.github.egeozdemirr.corebank.itgc.domain.retention.Retained.Decision;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * What was decided about an alert outside a case (ADR-0032).
 *
 * @param sampled    whether a supervisor has to review the dismissal, which is final only then
 * @param reviewedAt empty until the review
 */
public record AlertTriage(UUID eventId, UUID alertId, Verdict verdict, boolean sampled, Instant dismissedAt,
                          Optional<Instant> reviewedAt) {

    /** What was decided last. */
    public enum Verdict { DISMISSED, DISMISSAL_UPHELD, DISMISSAL_OVERTURNED }

    public AlertTriage {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(alertId, "alertId");
        Objects.requireNonNull(verdict, "verdict");
        Objects.requireNonNull(dismissedAt, "dismissedAt");
        Objects.requireNonNull(reviewedAt, "reviewedAt");
    }

    /** Empty while the dismissal is not final; an overturned one leads to a case, whose closure decides. */
    Optional<Decision> finalDismissal() {
        return switch (verdict) {
            case DISMISSED -> sampled ? Optional.empty() : Optional.of(new Decision(dismissedAt, Optional.empty()));
            case DISMISSAL_UPHELD -> Optional.of(new Decision(reviewedAt.orElse(dismissedAt), Optional.empty()));
            case DISMISSAL_OVERTURNED -> Optional.empty();
        };
    }
}
