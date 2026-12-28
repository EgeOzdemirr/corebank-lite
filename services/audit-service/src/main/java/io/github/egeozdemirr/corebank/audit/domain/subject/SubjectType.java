package io.github.egeozdemirr.corebank.audit.domain.subject;

/** What an audit record can be about and be found by (ADR-0039). */
public enum SubjectType {

    /** A bank account, never a login. */
    ACCOUNT,
    TRANSFER,
    CUSTOMER,
    /** An alert of transaction monitoring. */
    ALERT,
    /** A case of transaction monitoring. */
    CASE,
    /** An entry of the sanctions whitelist: whoever opens its note leaves a record that names nothing else. */
    WHITELIST_ENTRY
}
