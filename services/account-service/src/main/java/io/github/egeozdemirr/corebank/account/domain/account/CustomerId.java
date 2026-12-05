package io.github.egeozdemirr.corebank.account.domain.account;

import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Identity of the customer who owns an account; issued by customer-service. Serializable because the requester of an
 * HTTP request carries it inside Spring Security's authentication, which is serializable.
 */
public record CustomerId(UUID value) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public CustomerId {
        Objects.requireNonNull(value, "value");
    }

    public static CustomerId newId() {
        return new CustomerId(UUID.randomUUID());
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
