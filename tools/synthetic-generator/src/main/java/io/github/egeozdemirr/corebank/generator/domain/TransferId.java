package io.github.egeozdemirr.corebank.generator.domain;

import java.util.Objects;
import java.util.UUID;

/** A transfer's id. */
public record TransferId(UUID value) {

    public TransferId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
