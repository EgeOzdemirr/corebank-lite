package io.github.egeozdemirr.corebank.itgc.domain.acceptance;

import java.time.LocalDate;
import java.util.Objects;

/**
 * How long a risk is accepted: never for good, and looked at again before it ends.
 *
 * @param validUntil the last day the acceptance counts
 * @param nextReview when its owner has to look at it again
 */
public record AcceptancePeriod(LocalDate acceptedOn, LocalDate validUntil, LocalDate nextReview) {

    public AcceptancePeriod {
        Objects.requireNonNull(acceptedOn, "acceptedOn");
        Objects.requireNonNull(validUntil, "validUntil");
        Objects.requireNonNull(nextReview, "nextReview");
        if (nextReview.isBefore(acceptedOn) || nextReview.isAfter(validUntil)) {
            throw new IllegalArgumentException("a risk acceptance is reviewed after it began and before it ends");
        }
    }

    public AcceptanceState stateOn(LocalDate day) {
        if (day.isBefore(acceptedOn)) {
            return AcceptanceState.NOT_YET_IN_FORCE;
        }
        return day.isAfter(validUntil) ? AcceptanceState.EXPIRED : AcceptanceState.IN_FORCE;
    }

    public boolean reviewOverdueOn(LocalDate day) {
        return day.isAfter(nextReview);
    }
}
