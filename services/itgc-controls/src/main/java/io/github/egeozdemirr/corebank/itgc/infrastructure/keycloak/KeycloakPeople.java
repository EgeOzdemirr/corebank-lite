package io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak;

import io.github.egeozdemirr.corebank.itgc.application.PeopleDirectory;
import io.github.egeozdemirr.corebank.itgc.domain.access.PersonAccount;
import io.github.egeozdemirr.corebank.itgc.domain.access.UserAccount;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak.KeycloakAccounts.User;
import io.github.egeozdemirr.corebank.itgc.infrastructure.source.SourceReader;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

/** People's accounts; the members of the customers' group are customers, everybody else is staff. */
@Component
class KeycloakPeople implements PeopleDirectory {

    private static final ParameterizedTypeReference<List<Group>> GROUPS = new ParameterizedTypeReference<>() {
    };

    private final SourceReader keycloak;
    private final KeycloakAccounts accounts;
    private final KeycloakProperties properties;

    KeycloakPeople(SourceReader keycloak, KeycloakAccounts accounts, KeycloakProperties properties) {
        this.keycloak = keycloak;
        this.accounts = accounts;
        this.properties = properties;
    }

    @Override
    public List<PersonAccount> people() {
        accounts.requireOwnRolesVisible();
        Set<String> customers = customers();
        return accounts.people().stream().flatMap(user -> person(user, customers).stream()).toList();
    }

    private Set<String> customers() {
        String group = keycloak.read(GROUPS, "/groups?exact=true&search={name}", properties.customersGroup())
                .orElse(List.of()).stream().filter(found -> properties.customersGroup().equals(found.name()))
                .map(Group::id).findFirst().orElseThrow(KeycloakAccounts::unexpected);
        Set<String> members = new HashSet<>();
        int read = 0;
        List<User> page;
        do {
            page = keycloak.read(KeycloakAccounts.USERS,
                    "/groups/{id}/members?briefRepresentation=true&first={first}&max={max}", group, read,
                    properties.pageSize()).orElseThrow(KeycloakAccounts::unexpected);
            page.forEach(member -> members.add(member.id()));
            read += page.size();
        } while (page.size() == properties.pageSize());
        return members;
    }

    /** Empty if the account was deleted after it was listed. */
    private Optional<PersonAccount> person(User user, Set<String> customers) {
        return accounts.realmRolesOf(user).map(effective -> {
            Set<String> roles = new HashSet<>(effective);
            roles.removeAll(properties.ordinaryRealmRoles());
            return new PersonAccount(new UserAccount(new Subject(user.id(), user.username()), user.kind(),
                    user.enabled(), roles), createdAt(user), customers.contains(user.id()));
        });
    }

    private static Instant createdAt(User user) {
        if (user.createdTimestamp() == null) {
            throw KeycloakAccounts.unexpected();
        }
        return Instant.ofEpochMilli(user.createdTimestamp());
    }

    record Group(String id, String name) {
    }
}
