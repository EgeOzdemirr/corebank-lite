package io.github.egeozdemirr.corebank.openbanking.application;

import java.util.List;

/** One page of an account's ledger lines, newest first. */
public record EntryPage(List<AccountEntry> entries, int page, int size, long totalEntries) {

    public EntryPage {
        entries = List.copyOf(entries);
    }
}
