package io.github.egeozdemirr.corebank.aml.domain.event;

import java.util.Objects;
import java.util.UUID;

/** The envelope's {@code eventId}: the same event delivered twice carries the same id (ADR-0007, ADR-0010). */
public record EventId(UUID value) {

    public EventId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
