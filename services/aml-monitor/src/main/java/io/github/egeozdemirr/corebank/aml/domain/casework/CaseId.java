package io.github.egeozdemirr.corebank.aml.domain.casework;

import java.util.Objects;
import java.util.UUID;

/** A case, by id. */
public record CaseId(UUID value) {

    public CaseId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
