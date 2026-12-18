package io.github.egeozdemirr.corebank.aml.domain.alert;

import java.util.Objects;
import java.util.UUID;

/** An alert's id, derived from the rule version, the account and the window: the same match is one alert. */
public record AlertId(UUID value) {

    public AlertId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
