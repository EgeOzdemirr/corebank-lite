package io.github.egeozdemirr.corebank.openbanking.domain.consent;

import java.util.Objects;
import java.util.UUID;

/** The customer who owns the accounts and authorises the consent. */
public record CustomerId(UUID value) {

    public CustomerId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
