package io.github.egeozdemirr.corebank.itgc.domain.review;

import java.time.Instant;
import java.util.Objects;

/** One reviewer's verdict on one account of a review. It is final: a new review decides anew. */
public record AccessDecision(String accountId, ReviewVerdict verdict, ReviewReason reason, String decidedBy,
                             Instant decidedAt) {

    public AccessDecision {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(verdict, "verdict");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(decidedBy, "decidedBy");
        Objects.requireNonNull(decidedAt, "decidedAt");
        if (accountId.equals(decidedBy)) {
            throw AccessReviewException.ownAccess();
        }
    }
}
