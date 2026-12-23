package io.github.egeozdemirr.corebank.aml.infrastructure.security;

/** Realm roles this service checks (ADR-0012, ADR-0028); the names are fixed and shared with the realm export. */
final class Roles {

    /** Triages alerts and works cases. */
    static final String AML_ANALYST = "AML_ANALYST";
    /** Approves what an analyst proposes; never the same person (segregation of duties). */
    static final String AML_SUPERVISOR = "AML_SUPERVISOR";

    /**
     * Internal audit, which must not depend on the people it audits: opens the notes of whitelist entries, dismissals
     * and cases (ADR-0031, ADR-0032), downloads the evidence packs of closed cases (ADR-0034) and reads nothing else
     * here; it finds the decisions in the audit trail.
     */
    static final String AUDIT_READ = "AUDIT_READ";

    private Roles() {
    }
}
