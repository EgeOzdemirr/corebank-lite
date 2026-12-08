package io.github.egeozdemirr.corebank.account.domain.reconciliation;

import java.util.List;
import java.util.Objects;

/**
 * What the checks of one run saw, all in the same snapshot of the books (ADR-0023).
 *
 * @param accountsChecked the customer accounts compared with the ledger
 * @param postingsChecked the postings whose lines were added up
 * @param imbalances      every difference found; empty when the books balance
 */
public record ReconciliationFindings(long accountsChecked, long postingsChecked, List<Imbalance> imbalances) {

    public ReconciliationFindings {
        if (accountsChecked < 0 || postingsChecked < 0) {
            throw new IllegalArgumentException("Checked counts cannot be negative");
        }
        imbalances = List.copyOf(Objects.requireNonNull(imbalances, "imbalances"));
    }
}
