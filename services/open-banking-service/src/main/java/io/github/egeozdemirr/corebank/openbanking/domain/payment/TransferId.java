package io.github.egeozdemirr.corebank.openbanking.domain.payment;

import java.util.Objects;
import java.util.UUID;

/** The transfer transfer-service created for an authorised payment. */
public record TransferId(UUID value) {

    public TransferId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
