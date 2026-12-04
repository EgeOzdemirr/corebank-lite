package io.github.egeozdemirr.corebank.account.domain.ledger;

/** Business reason of a posting; kept on every ledger line so the ledger can be audited without other tables. */
public enum PostingType {
    /** Opening deposit of a new customer account, funded by the currency's funding account. */
    OPENING_DEPOSIT(false, false),
    /** Money moved between two customer accounts on behalf of transfer-service. */
    TRANSFER(true, true),
    /** A transfer's money moved back: the opposite lines of the transfer posting it names (ADR-0009). */
    REVERSAL(true, false);

    private final boolean customerAccountsOnly;
    private final boolean reversible;

    PostingType(boolean customerAccountsOnly, boolean reversible) {
        this.customerAccountsOnly = customerAccountsOnly;
        this.reversible = reversible;
    }

    /** Only transfers can be reversed; an opening deposit or a reversal cannot. */
    public boolean reversible() {
        return reversible;
    }

    /** True if every line must belong to a customer account; the bank's own accounts are then not allowed. */
    public boolean customerAccountsOnly() {
        return customerAccountsOnly;
    }
}
