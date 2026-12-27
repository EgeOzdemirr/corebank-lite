package io.github.egeozdemirr.corebank.account.domain.viewing;

/**
 * Why staff look at a customer's data (ADR-0037): a code, never free text, which could name a person. It is recorded
 * with the view, so a new reason is a change of this list.
 */
public enum ViewReason {
    /** The customer asked for something: at the counter, on the phone, in writing. */
    CUSTOMER_REQUEST,
    /** A transaction is checked, whether it is about to be decided on or has been. */
    TRANSACTION_REVIEW,
    /** The customer complained. */
    COMPLAINT,
    /** An incident, a finding or a suspicion is looked into. */
    INVESTIGATION
}
