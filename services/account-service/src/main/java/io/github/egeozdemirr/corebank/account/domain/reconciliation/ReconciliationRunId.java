package io.github.egeozdemirr.corebank.account.domain.reconciliation;

import java.util.Objects;
import java.util.UUID;

/** Identity of a reconciliation run. */
public record ReconciliationRunId(UUID value) {

    public ReconciliationRunId {
        Objects.requireNonNull(value, "value");
    }

    public static ReconciliationRunId newId() {
        return new ReconciliationRunId(UUID.randomUUID());
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
