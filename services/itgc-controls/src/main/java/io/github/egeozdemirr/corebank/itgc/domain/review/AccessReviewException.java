package io.github.egeozdemirr.corebank.itgc.domain.review;

import io.github.egeozdemirr.corebank.itgc.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.itgc.domain.exception.ErrorCategory;
import java.util.UUID;

/** Why an access review refuses a request. No message repeats the reason somebody wrote or names a person. */
public final class AccessReviewException extends DomainException {

    private static final long serialVersionUID = 1L;

    private AccessReviewException(ErrorCategory category, String errorCode, String message) {
        super(category, errorCode, message);
    }

    public static AccessReviewException noSuchReview(UUID reviewId) {
        return new AccessReviewException(ErrorCategory.NOT_FOUND, "ACCESS_REVIEW_NOT_FOUND",
                "access review " + reviewId + " not found");
    }

    public static AccessReviewException notInReview(UUID reviewId) {
        return new AccessReviewException(ErrorCategory.NOT_FOUND, "ACCOUNT_NOT_IN_REVIEW",
                "access review " + reviewId + " has no such account");
    }

    public static AccessReviewException ownAccess() {
        return new AccessReviewException(ErrorCategory.FORBIDDEN, "OWN_ACCESS",
                "nobody decides on their own access, whichever of their accounts it is");
    }

    public static AccessReviewException unknownReviewer() {
        return new AccessReviewException(ErrorCategory.FORBIDDEN, "REVIEWER_NOT_IN_REVIEW",
                "the reviewer is no employee in this review, so nobody can tell whose access is their own");
    }

    static AccessReviewException somebodyElsesDuty(ReviewDuty duty) {
        return duty == ReviewDuty.INDEPENDENT_APPROVAL
                ? new AccessReviewException(ErrorCategory.FORBIDDEN, "INDEPENDENT_APPROVAL_REQUIRED",
                        "a control reviewer's access is decided on by " + ReviewDuty.SECURITY_OFFICER
                                + " only, held when the review was opened and now")
                : new AccessReviewException(ErrorCategory.FORBIDDEN, "CONTROL_REVIEWER_REQUIRED",
                        "this access is decided on by " + ReviewDuty.CONTROL_REVIEWER
                                + " only, held when the review was opened and now");
    }

    public static AccessReviewException alreadyDecided() {
        return new AccessReviewException(ErrorCategory.CONFLICT, "ALREADY_DECIDED",
                "this account is already decided; a new review decides on it again");
    }

    public static AccessReviewException superseded() {
        return new AccessReviewException(ErrorCategory.CONFLICT, "ACCESS_REVIEW_SUPERSEDED",
                "a newer access review has replaced this one");
    }

    static AccessReviewException reasonLength() {
        return new AccessReviewException(ErrorCategory.RULE_VIOLATION, "INVALID_REASON", "a reason has "
                + ReviewReason.MINIMUM_LENGTH + " to " + ReviewReason.MAXIMUM_LENGTH + " characters");
    }

    static AccessReviewException reasonWithPersonalNumber() {
        return new AccessReviewException(ErrorCategory.RULE_VIOLATION, "INVALID_REASON",
                "a reason holds no identity, account or phone number");
    }
}
