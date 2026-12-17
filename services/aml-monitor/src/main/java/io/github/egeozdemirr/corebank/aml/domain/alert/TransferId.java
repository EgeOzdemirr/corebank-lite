package io.github.egeozdemirr.corebank.aml.domain.alert;

import java.util.Objects;
import java.util.UUID;

/** A transfer among an alert's triggering events. */
public record TransferId(UUID value) {

    public TransferId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
