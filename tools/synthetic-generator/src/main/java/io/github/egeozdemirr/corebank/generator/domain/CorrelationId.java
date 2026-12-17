package io.github.egeozdemirr.corebank.generator.domain;

import java.util.Objects;
import java.util.UUID;

/** Ties together every event of one simulated request. */
public record CorrelationId(UUID value) {

    public CorrelationId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
