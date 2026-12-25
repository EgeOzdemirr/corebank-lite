package io.github.egeozdemirr.corebank.itgc.infrastructure.security;

import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewDuty;

/** Realm roles this service checks (ADR-0012, ADR-0033); the names are fixed and shared with the realm export. */
final class Roles {

    /** Reviews who has which access, and the controls' results; never administers users nor works AML cases. */
    static final String ITGC_REVIEWER = ReviewDuty.CONTROL_REVIEWER;
    /** Information security: decides on the reviewers' own access in a review, and does nothing else here. */
    static final String INFOSEC_OFFICER = ReviewDuty.SECURITY_OFFICER;
    /** Internal audit and the bank's auditors: read what the controls found. */
    static final String AUDIT_READ = "AUDIT_READ";

    private Roles() {
    }
}
