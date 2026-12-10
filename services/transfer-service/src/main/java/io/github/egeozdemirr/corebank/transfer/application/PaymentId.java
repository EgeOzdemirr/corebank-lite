package io.github.egeozdemirr.corebank.transfer.application;

import java.util.Objects;
import java.util.UUID;

/** The id open-banking-service gave a payment (ADR-0026); it is the idempotency key of the payment's transfer. */
public record PaymentId(UUID value) {

    public PaymentId {
        Objects.requireNonNull(value, "value");
    }

    IdempotencyKey idempotencyKey() {
        return new IdempotencyKey(value.toString());
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
