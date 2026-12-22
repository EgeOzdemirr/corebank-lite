package io.github.egeozdemirr.corebank.aml.domain.whitelist;

/**
 * Why the party on the account is not the listed one (ADR-0031): what differs. The analyst's note says how that was
 * established, so that an auditor can take the decision again; the code alone is what events carry.
 */
public enum WhitelistReason {
    /** The names only resemble each other, such as two surnames that differ in their ending. */
    DIFFERENT_NAME,
    DIFFERENT_BIRTH_DATE,
    DIFFERENT_NATIONALITY,
    DIFFERENT_IDENTITY_DOCUMENT,
    /** One is a person and the other an organisation. */
    DIFFERENT_PARTY_TYPE
}
