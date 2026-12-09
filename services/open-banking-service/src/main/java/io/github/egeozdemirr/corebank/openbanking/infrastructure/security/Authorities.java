package io.github.egeozdemirr.corebank.openbanking.infrastructure.security;

/** The authorities the consent API checks (ADR-0026). */
final class Authorities {

    /** Realm role of a third party's client (the realm's {@code demo-tpp}); its client id names the third party. */
    static final String OB_TPP = "OB_TPP";
    /**
     * Given by {@link CallerTokenConverter} to a token with a {@code customer_id} claim, a customer's login; lower case
     * so that it can never be mistaken for a realm role.
     */
    static final String CUSTOMER = "customer";

    private Authorities() {
    }
}
