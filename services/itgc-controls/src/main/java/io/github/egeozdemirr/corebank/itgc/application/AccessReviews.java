package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.review.AccessDecision;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;
import io.github.egeozdemirr.corebank.itgc.domain.review.RecommendedRemoval;
import io.github.egeozdemirr.corebank.itgc.domain.review.StandingApproval;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The access reviews with their accounts and decisions; nothing in them is ever changed or removed. */
public interface AccessReviews {

    void add(AccessReview review);

    void addDecision(UUID reviewId, AccessDecision decision);

    Optional<AccessReview> find(UUID id);

    /** Like {@link #find}; the review then waits for this transaction before anybody else decides in it. */
    Optional<AccessReview> findForDecision(UUID id);

    /** The latest reviews, newest first. */
    List<AccessReviewSummary> latest(int limit);

    /** The reviews opened, or decided in, then or later, the earliest first. */
    List<AccessReview> activeSince(Instant start);

    /** The accounts whose latest decision, in whichever review, was to remove their access. */
    List<RecommendedRemoval> recommendedRemovals();

    /** The accounts whose latest decision, in whichever review, was to keep their access. */
    List<StandingApproval> standingApprovals();
}
