package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.review.AccessDecision;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReviewException;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewReason;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewScope;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewVerdict;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The access review campaign (ADR-0033): a reviewer opens it over the accounts as they are now, and reviewers decide on
 * each, information security on the reviewers' own accounts. A decision to remove is a recommendation. This service
 * writes nothing to Keycloak; ITGC-AR-01's next run says whether somebody followed it.
 */
@Service
public class AccessReviewService {

    private final PeopleDirectory directory;
    private final ReviewScope scope;
    private final AccessReviews reviews;
    private final AccessReviewRecorder recorder;
    private final Clock clock;

    public AccessReviewService(PeopleDirectory directory, ReviewScope scope, AccessReviews reviews,
                               AccessReviewRecorder recorder, Clock clock) {
        this.directory = directory;
        this.scope = scope;
        this.reviews = reviews;
        this.recorder = recorder;
        this.clock = clock;
    }

    /**
     * Opens a review; an unfinished earlier one is superseded. The accounts are read outside the transaction, which
     * would otherwise wait for another system.
     */
    public AccessReview open(String reviewer) {
        AccessReview review = AccessReview.opened(UUID.randomUUID(), reviewer, clock.instant(),
                scope.accountsOf(directory.people()));
        recorder.open(review);
        return review;
    }

    public AccessDecision decide(UUID reviewId, String accountId, ReviewVerdict verdict, ReviewReason reason,
                                 Reviewer reviewer) {
        AccessDecision decision = new AccessDecision(accountId, verdict, reason, reviewer.accountId(),
                clock.instant());
        recorder.decide(reviewId, decision, reviewer.realmRoles());
        return decision;
    }

    public AccessReview get(UUID reviewId) {
        return reviews.find(reviewId).orElseThrow(() -> AccessReviewException.noSuchReview(reviewId));
    }

    public List<AccessReviewSummary> latest(int limit) {
        return reviews.latest(limit);
    }
}
