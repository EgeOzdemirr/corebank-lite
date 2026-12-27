package io.github.egeozdemirr.corebank.account.application;

import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * A look at accounts that is to be recorded (ADR-0037): identifiers only, nothing of what was shown.
 *
 * @param accounts the accounts shown, or the one that was refused
 */
public record AccountView(AccountViewer viewer, ViewedResource resource, Outcome outcome, List<AccountId> accounts,
                          Instant viewedAt) {

    public AccountView {
        Objects.requireNonNull(viewer, "viewer");
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(outcome, "outcome");
        accounts = List.copyOf(accounts);
        Objects.requireNonNull(viewedAt, "viewedAt");
    }

    /** The names are part of the published event. */
    public enum Outcome {
        SHOWN,
        /** The account exists and is not theirs to see; they are told that it does not exist (ADR-0012). */
        REFUSED
    }
}
