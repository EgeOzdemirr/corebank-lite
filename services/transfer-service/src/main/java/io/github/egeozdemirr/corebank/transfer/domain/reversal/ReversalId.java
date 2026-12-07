package io.github.egeozdemirr.corebank.transfer.domain.reversal;

import java.util.Objects;
import java.util.UUID;

/**
 * Identity of a reversal. It is also the id of the compensating REVERSAL posting (ADR-0009), so a reversal posted
 * again after an unknown outcome is recognised by the ledger as the same one.
 */
public record ReversalId(UUID value) {

    public ReversalId {
        Objects.requireNonNull(value, "value");
    }

    public static ReversalId newId() {
        return new ReversalId(UUID.randomUUID());
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
