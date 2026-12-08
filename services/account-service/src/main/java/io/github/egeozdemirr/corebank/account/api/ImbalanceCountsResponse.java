package io.github.egeozdemirr.corebank.account.api;

import io.github.egeozdemirr.corebank.account.domain.reconciliation.ImbalanceCounts;

/** How many differences a run found per check (ADR-0023). */
public record ImbalanceCountsResponse(int accountBalances, int currencyTotals, int postingTotals) {

    static ImbalanceCountsResponse from(ImbalanceCounts counts) {
        return new ImbalanceCountsResponse(counts.accountBalances(), counts.currencyTotals(), counts.postingTotals());
    }
}
