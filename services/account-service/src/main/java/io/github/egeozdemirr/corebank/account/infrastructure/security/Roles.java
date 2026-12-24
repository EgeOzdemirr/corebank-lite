package io.github.egeozdemirr.corebank.account.infrastructure.security;

/** Realm roles this service checks (ADR-0012); the names are fixed and shared with the realm export. */
final class Roles {

    static final String ACCOUNT_ADMIN = "ACCOUNT_ADMIN";
    /** Reads the nightly reconciliation's runs (ADR-0023), as it reads the audit trail (ADR-0021). */
    static final String AUDIT_READ = "AUDIT_READ";
    /** Held only by itgc-controls' service account (ADR-0033): reads the reconciliation's runs and nothing else. */
    static final String ITGC_COLLECTOR = "ITGC_COLLECTOR";
    /** Held only by transfer-service's service account; allows every internal gRPC call (ADR-0013). */
    static final String LEDGER_POSTING = "LEDGER_POSTING";
    /**
     * Held only by open-banking-service's service account; allows the gRPC lookups of a customer account and nothing
     * that writes (ADR-0013, ADR-0026).
     */
    static final String ACCOUNT_LOOKUP = "ACCOUNT_LOOKUP";

    private Roles() {
    }
}
