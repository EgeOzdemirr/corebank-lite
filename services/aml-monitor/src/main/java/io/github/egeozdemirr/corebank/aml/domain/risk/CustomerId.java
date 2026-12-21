package io.github.egeozdemirr.corebank.aml.domain.risk;

import java.util.Objects;
import java.util.UUID;

/** The customer an account belongs to, as its opening names them; an identifier, never a name. */
public record CustomerId(UUID value) {

    public CustomerId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
