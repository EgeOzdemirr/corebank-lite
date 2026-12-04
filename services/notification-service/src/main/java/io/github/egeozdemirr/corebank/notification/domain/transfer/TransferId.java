package io.github.egeozdemirr.corebank.notification.domain.transfer;

import java.util.Objects;
import java.util.UUID;

/** Identity of a transfer in transfer-service. */
public record TransferId(UUID value) {

    public TransferId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
