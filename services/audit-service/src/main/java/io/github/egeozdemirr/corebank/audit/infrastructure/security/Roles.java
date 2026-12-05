package io.github.egeozdemirr.corebank.audit.infrastructure.security;

/** Realm roles this service checks (ADR-0012); the names are fixed and shared with the realm export. */
final class Roles {

    static final String AUDIT_READ = "AUDIT_READ";

    private Roles() {
    }
}
