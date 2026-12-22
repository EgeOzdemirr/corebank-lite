package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import java.util.Objects;

/**
 * What an analyst decides about: whether the party on this account is this listed entry (ADR-0031). Every matching name
 * is an alert of its own, and all alerts on the same account and entry carry the same key, so a case can collect them.
 * An entry's id is unique only within its list, so the list is part of the key; the list's version is not, so the key
 * stays the same when a new version still lists the entry.
 */
public record MatchGroupingKey(AccountId account, SanctionsSource source, ListEntryId entry) {

    public MatchGroupingKey {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(entry, "entry");
    }

    /** The key as events and the database hold it; only the entry's id, the last part, may contain a slash. */
    @Override
    public String toString() {
        return account + "/" + source + "/" + entry;
    }
}
