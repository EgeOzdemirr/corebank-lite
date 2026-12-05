package io.github.egeozdemirr.corebank.transfer.domain.account;

import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * The customer an account belongs to, as account-service records it, and the customer a login acts for (the token's
 * {@code customer_id} claim, ADR-0012). Serializable because the authenticated requester that carries it is kept in
 * the security context.
 */
public record CustomerId(UUID value) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public CustomerId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
