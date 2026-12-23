package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import java.util.Objects;
import java.util.Optional;

/**
 * That one analyst dismissed an alert, and why (ADR-0032, K10). A share of dismissals is sampled for a supervisor's
 * review; the sample is drawn when the alert is dismissed, and only supervisors see which ones it holds.
 */
public record Dismissal(AlertId alert, AccountId account, DismissalReason reason, StaffAction dismissed,
                        boolean sampled, Optional<DismissalReview> review) {

    public Dismissal {
        Objects.requireNonNull(alert, "alert");
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(dismissed, "dismissed");
        Objects.requireNonNull(review, "review");
    }

    public Dismissal reviewed(ReviewVerdict verdict, StaffAction by) {
        if (!sampled) {
            throw TriageRefusedException.notSampled();
        }
        if (review.isPresent()) {
            throw TriageRefusedException.alreadyReviewed();
        }
        if (by.by().equals(dismissed.by())) {
            throw TriageRefusedException.selfReview();
        }
        return new Dismissal(alert, account, reason, dismissed, true, Optional.of(new DismissalReview(verdict, by)));
    }

    public boolean isOverturned() {
        return review.filter(given -> given.verdict() == ReviewVerdict.OVERTURNED).isPresent();
    }

    /** The latest thing that was done: the review, or the dismissal itself. */
    public StaffAction latestAction() {
        return review.map(DismissalReview::reviewed).orElse(dismissed);
    }
}
