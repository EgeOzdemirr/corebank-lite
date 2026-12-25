package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.review.AccessDecision;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;

/** Announces each step of an access review, in the transaction that stores it. */
public interface AccessReviewEvents {

    void opened(AccessReview review);

    /** @param review the review with the decision in it */
    void decided(AccessReview review, AccessDecision decision);
}
