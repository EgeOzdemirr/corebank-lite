package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import org.jspecify.annotations.Nullable;

/** A dismissal in the supervisors' sample, with its alert in short; the alert's own page explains it. */
public record DismissalToReviewResponse(AlertSummaryResponse alert, @Nullable DismissalResponse dismissal) {

    static DismissalToReviewResponse from(TriagedAlert triaged) {
        return new DismissalToReviewResponse(AlertSummaryResponse.from(triaged),
                triaged.dismissal().map(DismissalResponse::from).orElse(null));
    }
}
