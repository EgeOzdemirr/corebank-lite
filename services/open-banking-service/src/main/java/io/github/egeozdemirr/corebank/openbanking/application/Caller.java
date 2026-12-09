package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import java.util.Optional;

/**
 * Who calls the consent API, from the validated access token (ADR-0026): a customer, identified by the token's
 * {@code customer_id}, or a third party, identified by its client id. The security rules let each kind reach only its
 * own endpoints, so a use case asking for the other kind is a programming error.
 */
public record Caller(Optional<CustomerId> customer, Optional<TppClientId> tpp) {

    /** A valid token of someone who is neither, such as a staff member: reaches no endpoint of the consent API. */
    public static final Caller NEITHER = new Caller(Optional.empty(), Optional.empty());

    public static Caller ofCustomer(CustomerId customer) {
        return new Caller(Optional.of(customer), Optional.empty());
    }

    public static Caller ofTpp(TppClientId tpp) {
        return new Caller(Optional.empty(), Optional.of(tpp));
    }

    public CustomerId requireCustomer() {
        return customer.orElseThrow(() -> new IllegalStateException("The caller is not a customer"));
    }

    public TppClientId requireTpp() {
        return tpp.orElseThrow(() -> new IllegalStateException("The caller is not a third party"));
    }
}
