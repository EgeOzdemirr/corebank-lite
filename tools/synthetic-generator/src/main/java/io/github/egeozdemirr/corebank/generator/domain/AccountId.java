package io.github.egeozdemirr.corebank.generator.domain;

import java.util.Objects;
import java.util.UUID;

/** An account's id; the partition key of its events. */
public record AccountId(UUID value) {

    public AccountId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
