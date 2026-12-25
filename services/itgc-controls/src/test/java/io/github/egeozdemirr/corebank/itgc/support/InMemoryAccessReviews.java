package io.github.egeozdemirr.corebank.itgc.support;

import io.github.egeozdemirr.corebank.itgc.application.AccessReviewEvents;
import io.github.egeozdemirr.corebank.itgc.application.AccessReviewSummary;
import io.github.egeozdemirr.corebank.itgc.application.AccessReviews;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessDecision;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;
import io.github.egeozdemirr.corebank.itgc.domain.review.RecommendedRemoval;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** The reviews in memory, and the steps announced about them. */
public final class InMemoryAccessReviews implements AccessReviews, AccessReviewEvents {

    private final Map<UUID, AccessReview> reviews = new LinkedHashMap<>();
    private final List<AccessReview> announced = new ArrayList<>();
    private final List<RecommendedRemoval> removals = new ArrayList<>();

    @Override
    public void add(AccessReview review) {
        reviews.put(review.id(), review);
    }

    @Override
    public void addDecision(UUID reviewId, AccessDecision decision) {
        reviews.computeIfPresent(reviewId, (id, review) -> review.decide(decision));
    }

    @Override
    public Optional<AccessReview> find(UUID id) {
        return Optional.ofNullable(reviews.get(id));
    }

    @Override
    public Optional<AccessReview> findForDecision(UUID id) {
        return find(id);
    }

    @Override
    public List<AccessReviewSummary> latest(int limit) {
        return reviews.values().stream().limit(limit).map(review -> new AccessReviewSummary(review.id(),
                review.openedBy(), review.openedAt(), review.status(), review.accounts().size(),
                review.decisions().size(), 0)).toList();
    }

    @Override
    public List<RecommendedRemoval> recommendedRemovals() {
        return List.copyOf(removals);
    }

    public void recommend(RecommendedRemoval removal) {
        removals.add(removal);
    }

    @Override
    public void opened(AccessReview review) {
        announced.add(review);
    }

    @Override
    public void decided(AccessReview review, AccessDecision decision) {
        announced.add(review);
    }

    /** Each announced step as the review stood then. */
    public List<AccessReview> announced() {
        return List.copyOf(announced);
    }
}
