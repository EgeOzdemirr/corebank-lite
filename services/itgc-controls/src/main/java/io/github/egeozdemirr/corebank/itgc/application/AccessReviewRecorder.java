package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.review.AccessDecision;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReviewException;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Stores each step of an access review and announces it together: neither exists without the other. */
@Service
public class AccessReviewRecorder {

    private final AccessReviews reviews;
    private final AccessReviewEvents events;

    public AccessReviewRecorder(AccessReviews reviews, AccessReviewEvents events) {
        this.reviews = reviews;
        this.events = events;
    }

    @Transactional
    public void open(AccessReview review) {
        reviews.add(review);
        events.opened(review);
    }

    /**
     * One decision at a time in a review, so two reviewers cannot decide on the same account.
     *
     * @param rolesNow the realm roles of whoever decides
     */
    @Transactional
    public void decide(UUID reviewId, AccessDecision decision, Set<String> rolesNow) {
        AccessReview decided = reviews.findForDecision(reviewId)
                .orElseThrow(() -> AccessReviewException.noSuchReview(reviewId)).decide(decision, rolesNow);
        reviews.addDecision(reviewId, decision);
        events.decided(decided, decision);
    }
}
