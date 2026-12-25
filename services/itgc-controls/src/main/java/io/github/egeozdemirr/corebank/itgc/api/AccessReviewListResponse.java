package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.application.AccessReviewSummary;
import java.util.List;

/** The latest access reviews, newest first. */
record AccessReviewListResponse(List<AccessReviewSummary> reviews) {
}
