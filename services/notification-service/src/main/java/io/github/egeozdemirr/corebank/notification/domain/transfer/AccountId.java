package io.github.egeozdemirr.corebank.notification.domain.transfer;

import java.util.Objects;
import java.util.UUID;

/** Identity of an account in account-service; notifications are addressed to its holder. */
public record AccountId(UUID value) {

    public AccountId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
