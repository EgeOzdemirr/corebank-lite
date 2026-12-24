package io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak;

import io.github.egeozdemirr.corebank.itgc.application.UserDirectory;
import io.github.egeozdemirr.corebank.itgc.domain.access.UserAccount;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak.KeycloakAccounts.User;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/** The realm's accounts with their id, login, state and effective realm roles. */
@Component
class KeycloakUserDirectory implements UserDirectory {

    private final KeycloakAccounts accounts;

    KeycloakUserDirectory(KeycloakAccounts accounts) {
        this.accounts = accounts;
    }

    @Override
    public List<UserAccount> accounts() {
        requireOwnRolesVisible();
        return Stream.concat(accounts.people().stream(), accounts.serviceAccounts().stream())
                .flatMap(user -> account(user).stream()).toList();
    }

    /**
     * Keycloak answers some questions the caller has no right to with an empty list instead of a refusal. This
     * service's account holds a role for certain: if even that one is hidden, no answer about anybody else counts.
     */
    private void requireOwnRolesVisible() {
        accounts.realmRolesOf(accounts.ownAccount())
                .filter(Predicate.not(Set::isEmpty))
                .orElseThrow(() -> new SourceUnavailableException(UnavailableReason.OWN_RIGHTS_NOT_VISIBLE));
    }

    /** Empty if the account was deleted after it was listed. */
    private Optional<UserAccount> account(User user) {
        return accounts.realmRolesOf(user).map(roles -> new UserAccount(new Subject(user.id(), user.username()),
                user.kind(), user.enabled(), roles));
    }
}
