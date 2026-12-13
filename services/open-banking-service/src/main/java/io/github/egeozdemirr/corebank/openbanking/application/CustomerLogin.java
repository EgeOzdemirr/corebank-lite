package io.github.egeozdemirr.corebank.openbanking.application;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.CustomerUserId;
import java.util.Objects;

/**
 * A customer's login, from the validated access token: the customer ({@code customer_id}) and the login itself
 * ({@code sub}), which becomes the maker of a payment's transfer (ADR-0026).
 */
public record CustomerLogin(CustomerId customer, CustomerUserId user) {

    public CustomerLogin {
        Objects.requireNonNull(customer, "customer");
        Objects.requireNonNull(user, "user");
    }
}
