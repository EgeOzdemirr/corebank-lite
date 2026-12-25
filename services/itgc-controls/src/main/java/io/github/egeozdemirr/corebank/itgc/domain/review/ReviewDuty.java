package io.github.egeozdemirr.corebank.itgc.domain.review;

import java.util.Set;

/**
 * Whose decision an account is. The control reviewers decide on everybody but themselves: were they to decide on each
 * other, two of them could vouch for one another, so an account with their role is for information security, which has
 * no other part in the controls. Whoever holds both roles is not independent and decides as a control reviewer.
 */
public enum ReviewDuty {

    CONTROL_REVIEW, INDEPENDENT_APPROVAL;

    public static final String CONTROL_REVIEWER = "ITGC_REVIEWER";
    public static final String SECURITY_OFFICER = "INFOSEC_OFFICER";

    static ReviewDuty on(ReviewedAccount account) {
        return account.realmRoles().contains(CONTROL_REVIEWER) ? INDEPENDENT_APPROVAL : CONTROL_REVIEW;
    }

    /** The role counts only if it was held when the review was opened and is held now. */
    void requireOf(ReviewedAccount reviewer, Set<String> rolesNow) {
        if (!isGivenBy(reviewer.realmRoles()) || !isGivenBy(rolesNow)) {
            throw AccessReviewException.somebodyElsesDuty(this);
        }
    }

    private boolean isGivenBy(Set<String> realmRoles) {
        boolean controlReviewer = realmRoles.contains(CONTROL_REVIEWER);
        return this == CONTROL_REVIEW ? controlReviewer
                : realmRoles.contains(SECURITY_OFFICER) && !controlReviewer;
    }
}
