package io.github.egeozdemirr.corebank.generator.domain;

import java.util.Objects;
import java.util.UUID;

/** A published event's id; consumers deduplicate on it. */
public record EventId(UUID value) {

    public EventId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
