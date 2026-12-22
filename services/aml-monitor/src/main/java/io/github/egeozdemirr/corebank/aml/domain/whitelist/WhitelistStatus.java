package io.github.egeozdemirr.corebank.aml.domain.whitelist;

/** Where a whitelist entry stands. That an approved entry has run out follows from its end, not from a status. */
public enum WhitelistStatus {
    PROPOSED,
    APPROVED,
    REJECTED,
    REVOKED
}
