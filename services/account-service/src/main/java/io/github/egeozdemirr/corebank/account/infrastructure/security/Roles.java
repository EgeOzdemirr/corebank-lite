package io.github.egeozdemirr.corebank.account.infrastructure.security;

/** Realm roles this service checks (ADR-0012); the names are fixed and shared with the realm export. */
final class Roles {

    static final String ACCOUNT_ADMIN = "ACCOUNT_ADMIN";
    /** Held only by transfer-service's service account; needed for every internal gRPC call (ADR-0013). */
    static final String LEDGER_POSTING = "LEDGER_POSTING";

    private Roles() {
    }
}
