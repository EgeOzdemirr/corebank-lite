package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewStatus;
import java.time.Instant;
import java.util.UUID;

/** An access review without its accounts: where it stands and how much of it is done. */
public record AccessReviewSummary(UUID id, String openedBy, Instant openedAt, ReviewStatus status, int accountCount,
                                  int decidedCount, int removalCount) {
}
