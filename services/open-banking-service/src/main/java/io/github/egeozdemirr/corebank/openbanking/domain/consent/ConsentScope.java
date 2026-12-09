package io.github.egeozdemirr.corebank.openbanking.domain.consent;

/** What the third party may do with the consented accounts. */
public enum ConsentScope {
    /** Read balances and transactions. */
    ACCOUNT_INFORMATION,
    /** Start transfers from the accounts; each transfer is still confirmed by the customer. */
    PAYMENT_INITIATION
}
