package io.github.egeozdemirr.corebank.itgc.domain.access;

import java.time.Instant;
import java.util.Objects;

/** A person's account with what the access review needs besides its roles: since when it exists and whose it is. */
public record PersonAccount(UserAccount account, Instant createdAt, boolean customer) {

    public PersonAccount {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(createdAt, "createdAt");
    }

    public String id() {
        return account.subject().id();
    }

    public String login() {
        return account.subject().name();
    }
}
