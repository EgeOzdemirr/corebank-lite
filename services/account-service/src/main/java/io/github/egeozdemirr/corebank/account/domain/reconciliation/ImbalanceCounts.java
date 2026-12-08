package io.github.egeozdemirr.corebank.account.domain.reconciliation;

import java.util.Collection;
import java.util.Objects;

/** How many imbalances of each check a run found; what a run's summary and its metric show (ADR-0023). */
public record ImbalanceCounts(int accountBalances, int currencyTotals, int postingTotals) {

    public ImbalanceCounts {
        if (accountBalances < 0 || currencyTotals < 0 || postingTotals < 0) {
            throw new IllegalArgumentException("Imbalance counts cannot be negative");
        }
    }

    public static ImbalanceCounts of(Collection<Imbalance> imbalances) {
        Objects.requireNonNull(imbalances, "imbalances");
        return new ImbalanceCounts(count(imbalances, ImbalanceCheck.ACCOUNT_BALANCE),
                count(imbalances, ImbalanceCheck.CURRENCY_TOTAL), count(imbalances, ImbalanceCheck.POSTING_TOTAL));
    }

    public int of(ImbalanceCheck check) {
        return switch (check) {
            case ACCOUNT_BALANCE -> accountBalances;
            case CURRENCY_TOTAL -> currencyTotals;
            case POSTING_TOTAL -> postingTotals;
        };
    }

    public int total() {
        return accountBalances + currencyTotals + postingTotals;
    }

    private static int count(Collection<Imbalance> imbalances, ImbalanceCheck check) {
        return (int) imbalances.stream().filter(imbalance -> imbalance.check() == check).count();
    }
}
