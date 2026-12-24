package io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak;

import io.github.egeozdemirr.corebank.itgc.domain.access.AccountKind;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

/**
 * Accounts and their roles as Keycloak's admin API lists them. It leaves service accounts out of the list of users, so
 * each known client's is asked for by its login.
 */
@Component
class KeycloakAccounts {

    static final ParameterizedTypeReference<List<User>> USERS = new ParameterizedTypeReference<>() {
    };
    static final ParameterizedTypeReference<List<Role>> ROLES = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<User> USER = new ParameterizedTypeReference<>() {
    };
    private static final String SERVICE_ACCOUNT_PREFIX = "service-account-";

    private final KeycloakAdminReader keycloak;
    private final KeycloakProperties properties;

    KeycloakAccounts(KeycloakAdminReader keycloak, KeycloakProperties properties) {
        this.keycloak = keycloak;
        this.properties = properties;
    }

    /** Every account Keycloak lists: people's only. */
    List<User> people() {
        List<User> people = new ArrayList<>();
        List<User> page;
        do {
            page = keycloak.read(USERS, "/users?briefRepresentation=true&first={first}&max={max}", people.size(),
                    properties.pageSize()).orElseThrow(KeycloakAccounts::unexpected);
            people.addAll(page);
        } while (page.size() == properties.pageSize());
        return people;
    }

    /** The service accounts of the known clients. */
    List<User> serviceAccounts() {
        return properties.serviceClients().stream().flatMap(client -> serviceAccount(client).stream()).toList();
    }

    /** This service's own account, which holds rights for certain: whatever hides them hides everybody's. */
    User ownAccount() {
        return serviceAccount(properties.ownClient())
                .orElseThrow(() -> new SourceUnavailableException(UnavailableReason.OWN_RIGHTS_NOT_VISIBLE));
    }

    /** Empty if there is no such account any more. */
    Optional<User> byId(String id) {
        return keycloak.read(USER, "/users/{id}", id);
    }

    /** Effective realm roles, those from groups and composite roles included; empty if the account is gone. */
    Optional<Set<String>> realmRolesOf(User user) {
        return keycloak.read(ROLES, "/users/{id}/role-mappings/realm/composite", user.id())
                .map(KeycloakAccounts::namesOf);
    }

    private Optional<User> serviceAccount(String client) {
        return keycloak.read(USERS, "/users?briefRepresentation=true&exact=true&username={login}",
                SERVICE_ACCOUNT_PREFIX + client).orElseThrow(KeycloakAccounts::unexpected).stream().findFirst();
    }

    static Set<String> namesOf(List<Role> roles) {
        return roles.stream().map(Role::name).collect(Collectors.toUnmodifiableSet());
    }

    static SourceUnavailableException unexpected() {
        return new SourceUnavailableException(UnavailableReason.UNEXPECTED_ANSWER);
    }

    /** Only what the controls need; the names and addresses Keycloak also sends are not even read. */
    record User(String id, String username, boolean enabled) {

        AccountKind kind() {
            return username.startsWith(SERVICE_ACCOUNT_PREFIX) ? AccountKind.SERVICE : AccountKind.PERSON;
        }
    }

    record Role(String name) {
    }
}
