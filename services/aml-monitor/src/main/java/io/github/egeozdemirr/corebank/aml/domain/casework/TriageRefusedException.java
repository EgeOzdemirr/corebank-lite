package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.aml.domain.exception.ErrorCategory;
import java.io.Serial;

/** A decision about an alert that its state, or who takes it, does not allow (ADR-0032). */
public final class TriageRefusedException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    private TriageRefusedException(ErrorCategory category, String errorCode, String message) {
        super(category, errorCode, message);
    }

    public static TriageRefusedException noAlert(AlertId alert) {
        return new TriageRefusedException(ErrorCategory.NOT_FOUND, "ALERT_NOT_FOUND", "No alert " + alert);
    }

    public static TriageRefusedException noDismissal(AlertId alert) {
        return new TriageRefusedException(ErrorCategory.NOT_FOUND, "DISMISSAL_NOT_FOUND",
                "Alert " + alert + " has not been dismissed");
    }

    static TriageRefusedException alreadyDismissed() {
        return conflict("ALERT_ALREADY_DISMISSED", "The alert has already been dismissed");
    }

    static TriageRefusedException alreadyInCase() {
        return conflict("ALERT_ALREADY_IN_CASE", "The alert already belongs to a case");
    }

    static TriageRefusedException overturnedNeedsCase() {
        return conflict("DISMISSAL_OVERTURNED",
                "A supervisor overturned the alert's dismissal; it can only go into a case");
    }

    static TriageRefusedException alreadyReviewed() {
        return conflict("DISMISSAL_ALREADY_REVIEWED", "The dismissal has already been reviewed");
    }

    static TriageRefusedException notSampled() {
        return conflict("DISMISSAL_NOT_SAMPLED", "The dismissal is not in the sample for review");
    }

    static TriageRefusedException sanctionsAlertNeedsCase() {
        return new TriageRefusedException(ErrorCategory.RULE_VIOLATION, "SANCTIONS_ALERT_NEEDS_CASE",
                "A sanctions alert is closed only through a case, which a second person approves");
    }

    static TriageRefusedException selfReview() {
        return new TriageRefusedException(ErrorCategory.FORBIDDEN, "DISMISSAL_SELF_REVIEW",
                "A dismissal is reviewed by someone other than who dismissed the alert");
    }

    private static TriageRefusedException conflict(String errorCode, String message) {
        return new TriageRefusedException(ErrorCategory.CONFLICT, errorCode, message);
    }
}
