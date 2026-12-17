package io.github.egeozdemirr.corebank.generator.domain;

import java.util.Objects;
import java.util.UUID;

/** The customer an account belongs to. */
public record CustomerId(UUID value) {

    public CustomerId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
