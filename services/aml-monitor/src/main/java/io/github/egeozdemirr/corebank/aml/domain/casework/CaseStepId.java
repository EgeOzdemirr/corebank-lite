package io.github.egeozdemirr.corebank.aml.domain.casework;

import java.util.Objects;
import java.util.UUID;

/** One step of a case, by id; its note is encrypted for exactly this step. */
public record CaseStepId(UUID value) {

    public CaseStepId {
        Objects.requireNonNull(value, "value");
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
