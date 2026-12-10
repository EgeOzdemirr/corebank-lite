package io.github.egeozdemirr.corebank.openbanking.api;

import io.github.egeozdemirr.corebank.openbanking.application.AccountEntry;
import io.github.egeozdemirr.corebank.openbanking.application.EntryPage;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One page of the account's transactions, newest first; the other account of a transfer is not shown. */
public record TransactionsResponse(List<Transaction> transactions, int page, int size, long totalTransactions) {

    public TransactionsResponse {
        transactions = transactions == null ? List.of() : List.copyOf(transactions);
    }

    static TransactionsResponse from(EntryPage page) {
        return new TransactionsResponse(page.entries().stream().map(Transaction::from).toList(), page.page(),
                page.size(), page.totalEntries());
    }

    public record Transaction(UUID entryId, UUID postingId, String postingType, String direction,
                              AmountResponse amount, Instant postedAt) {

        static Transaction from(AccountEntry entry) {
            return new Transaction(entry.entryId(), entry.postingId(), entry.postingType(), entry.direction().name(),
                    AmountResponse.from(entry.amount()), entry.postedAt());
        }
    }
}
