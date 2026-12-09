package io.github.egeozdemirr.corebank.openbanking.domain.consent;

import java.util.Objects;
import java.util.UUID;

/** An account of account-service, referred to by id only: the consent keeps no IBAN (ADR-0026). */
public record AccountId(UUID value) {

    public AccountId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
