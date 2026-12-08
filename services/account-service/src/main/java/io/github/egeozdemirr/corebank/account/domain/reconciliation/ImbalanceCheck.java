package io.github.egeozdemirr.corebank.account.domain.reconciliation;

/** The comparisons of a reconciliation run (ADR-0023). */
public enum ImbalanceCheck {

    /** A customer account's stored balance differs from the signed sum of its ledger lines. */
    ACCOUNT_BALANCE,

    /** The ledger's lines in one currency do not add up to zero. */
    CURRENCY_TOTAL,

    /** The lines of one posting in one currency do not add up to zero. */
    POSTING_TOTAL
}
