package io.github.egeozdemirr.corebank.itgc.infrastructure.security;

/** Realm roles this service checks (ADR-0012, ADR-0033); the names are fixed and shared with the realm export. */
final class Roles {

    /** Reviews who has which access, and the controls' results; never administers users nor works AML cases. */
    static final String ITGC_REVIEWER = "ITGC_REVIEWER";
    /** Internal audit and the bank's auditors: read what the controls found. */
    static final String AUDIT_READ = "AUDIT_READ";

    private Roles() {
    }
}
