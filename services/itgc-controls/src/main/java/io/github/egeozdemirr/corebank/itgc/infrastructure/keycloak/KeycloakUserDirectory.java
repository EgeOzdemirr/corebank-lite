package io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak;

import io.github.egeozdemirr.corebank.itgc.application.UserDirectory;
import io.github.egeozdemirr.corebank.itgc.domain.access.AccountKind;
import io.github.egeozdemirr.corebank.itgc.domain.access.UserAccount;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

/**
 * The realm's accounts from Keycloak's admin API: id, login, state and effective realm roles, and none of the names and
 * addresses the API also sends. Keycloak leaves service accounts out of the list of users, so each known client's is
 * asked for by its login.
 */
@Component
class KeycloakUserDirectory implements UserDirectory {

    private static final ParameterizedTypeReference<List<User>> USERS = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<List<Role>> ROLES = new ParameterizedTypeReference<>() {
    };
    private static final String SERVICE_ACCOUNT_PREFIX = "service-account-";

    private final KeycloakAdminReader keycloak;
    private final KeycloakProperties properties;

    KeycloakUserDirectory(KeycloakAdminReader keycloak, KeycloakProperties properties) {
        this.keycloak = keycloak;
        this.properties = properties;
    }

    @Override
    public List<UserAccount> accounts() {
        requireOwnRolesVisible();
        Stream<UserAccount> people = people().stream().flatMap(user -> account(user, AccountKind.PERSON).stream());
        Stream<UserAccount> services = properties.serviceClients().stream()
                .flatMap(client -> serviceAccount(client).stream());
        return Stream.concat(people, services).toList();
    }

    /**
     * Keycloak answers some questions the caller has no right to with an empty list instead of a refusal. This
     * service's account holds a role for certain: if even that one is hidden, no answer about anybody else counts.
     */
    private void requireOwnRolesVisible() {
        serviceAccount(properties.ownClient())
                .filter(Predicate.not(account -> account.realmRoles().isEmpty()))
                .orElseThrow(() -> new SourceUnavailableException(UnavailableReason.OWN_RIGHTS_NOT_VISIBLE));
    }

    private List<User> people() {
        List<User> people = new ArrayList<>();
        List<User> page;
        do {
            page = keycloak.read(USERS, "/users?briefRepresentation=true&first={first}&max={max}", people.size(),
                    properties.pageSize()).orElseThrow(KeycloakUserDirectory::noRealm);
            people.addAll(page);
        } while (page.size() == properties.pageSize());
        return people;
    }

    private Optional<UserAccount> serviceAccount(String client) {
        return keycloak.read(USERS, "/users?briefRepresentation=true&exact=true&username={login}",
                        SERVICE_ACCOUNT_PREFIX + client).orElseThrow(KeycloakUserDirectory::noRealm).stream()
                .findFirst()
                .flatMap(user -> account(user, AccountKind.SERVICE));
    }

    /** Empty if the account was deleted after it was listed. */
    private Optional<UserAccount> account(User user, AccountKind kind) {
        return keycloak.read(ROLES, "/users/{id}/role-mappings/realm/composite", user.id())
                .map(roles -> new UserAccount(new Subject(user.id(), user.username()), kind, user.enabled(),
                        namesOf(roles)));
    }

    private static Set<String> namesOf(List<Role> roles) {
        return roles.stream().map(Role::name).collect(Collectors.toUnmodifiableSet());
    }

    private static SourceUnavailableException noRealm() {
        return new SourceUnavailableException(UnavailableReason.UNEXPECTED_ANSWER);
    }

    /** Only what the controls need; the rest of Keycloak's answer is not even read. */
    record User(String id, String username, boolean enabled) {
    }

    record Role(String name) {
    }
}
