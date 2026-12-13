package io.github.egeozdemirr.corebank.openbanking.domain.payment;

import java.util.Objects;
import java.util.UUID;

/** A payment of open-banking-service; transfer-service uses it as the transfer's idempotency key (ADR-0026). */
public record PaymentId(UUID value) {

    public PaymentId {
        Objects.requireNonNull(value, "value");
    }

    public static PaymentId newId() {
        return new PaymentId(UUID.randomUUID());
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
