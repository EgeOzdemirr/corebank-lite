package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.casework.Dismissal;
import io.github.egeozdemirr.corebank.aml.domain.casework.DismissalReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.DismissalReview;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReviewVerdict;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A dismissal and its review. That it was sampled is not shown, so no analyst learns which ones are looked at. */
public record DismissalResponse(UUID alertId, DismissalReason reasonCode, String dismissedBy, Instant dismissedAt,
                                @Nullable ReviewVerdict verdict, @Nullable String reviewedBy,
                                @Nullable Instant reviewedAt) {

    static DismissalResponse from(Dismissal dismissal) {
        DismissalReview review = dismissal.review().orElse(null);
        return new DismissalResponse(dismissal.alert().value(), dismissal.reason(),
                dismissal.dismissed().by().value(), dismissal.dismissed().at(),
                review == null ? null : review.verdict(),
                review == null ? null : review.reviewed().by().value(),
                review == null ? null : review.reviewed().at());
    }
}
