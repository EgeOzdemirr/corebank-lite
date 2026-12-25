package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.domain.review.AccessDecision;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewVerdict;
import java.time.Instant;

/** Who decided what about an account, and why. */
record AccessDecisionResponse(ReviewVerdict verdict, String reason, String decidedBy, Instant decidedAt) {

    static AccessDecisionResponse from(AccessDecision decision) {
        return new AccessDecisionResponse(decision.verdict(), decision.reason().text(), decision.decidedBy(),
                decision.decidedAt());
    }
}
