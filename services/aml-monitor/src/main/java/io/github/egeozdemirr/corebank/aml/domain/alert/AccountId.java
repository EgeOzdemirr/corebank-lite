package io.github.egeozdemirr.corebank.aml.domain.alert;

import java.util.Objects;
import java.util.UUID;

/** The account an alert is about. */
public record AccountId(UUID value) {

    public AccountId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
