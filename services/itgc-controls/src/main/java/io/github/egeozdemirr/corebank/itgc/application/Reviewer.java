package io.github.egeozdemirr.corebank.itgc.application;

import java.util.Objects;
import java.util.Set;

/** Who is deciding, as their token says: the account they are logged in with and its realm roles now. */
public record Reviewer(String accountId, Set<String> realmRoles) {

    public Reviewer {
        Objects.requireNonNull(accountId, "accountId");
        realmRoles = Set.copyOf(realmRoles);
    }
}
