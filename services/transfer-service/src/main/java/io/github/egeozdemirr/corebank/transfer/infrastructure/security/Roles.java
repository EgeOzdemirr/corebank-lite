package io.github.egeozdemirr.corebank.transfer.infrastructure.security;

import java.util.Set;

/** Realm roles this service checks (ADR-0012); the names are fixed and shared with the realm export. */
final class Roles {

    static final String TRANSFER_CREATE = "TRANSFER_CREATE";
    static final String TRANSFER_APPROVE = "TRANSFER_APPROVE";
    static final String TRANSFER_REVERSE = "TRANSFER_REVERSE";

    /** Roles that review other people's transfers and may therefore read any of them. */
    static final Set<String> REVIEWERS = Set.of(TRANSFER_APPROVE, TRANSFER_REVERSE);

    private Roles() {
    }
}
