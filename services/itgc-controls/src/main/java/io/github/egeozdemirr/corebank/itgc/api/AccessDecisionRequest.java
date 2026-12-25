package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewReason;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewVerdict;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** A reviewer's verdict on one account. Who decides comes from the token, never from here. */
record AccessDecisionRequest(
        @NotNull ReviewVerdict verdict,
        @NotBlank @Size(min = ReviewReason.MINIMUM_LENGTH, max = ReviewReason.MAXIMUM_LENGTH) String reason) {

    @Override
    public String toString() {
        return "AccessDecisionRequest[verdict=" + verdict + "]";
    }
}
