package io.github.egeozdemirr.corebank.itgc.domain.operations;

import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** One finished comparison of every account's balance with the ledger (ADR-0023). */
public record ReconciliationRun(UUID id, Instant finishedAt, boolean balanced, long accountsChecked,
                                long postingsChecked) {

    public ReconciliationRun {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(finishedAt, "finishedAt");
    }

    Subject subject() {
        return new Subject(id.toString(), "reconciliation of " + finishedAt);
    }

    ExaminedItem asItem() {
        return new ExaminedItem(subject(), Map.of(
                "finishedAt", finishedAt.toString(),
                "balanced", Boolean.toString(balanced),
                "accountsChecked", Long.toString(accountsChecked),
                "postingsChecked", Long.toString(postingsChecked)));
    }
}
