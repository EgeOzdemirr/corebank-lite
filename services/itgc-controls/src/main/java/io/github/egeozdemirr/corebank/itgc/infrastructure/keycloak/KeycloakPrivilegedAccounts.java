package io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak;

import io.github.egeozdemirr.corebank.itgc.application.PrivilegedAccountSource;
import io.github.egeozdemirr.corebank.itgc.domain.access.AccountKind;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.AccountSystem;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.PrivilegedAccount;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.RoleChange;
import io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak.KeycloakAccounts.Role;
import io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak.KeycloakAccounts.User;
import io.github.egeozdemirr.corebank.itgc.infrastructure.source.SourceReader;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

/**
 * The realm's privileged accounts: whoever holds a role of Keycloak's own management client or a realm role named as
 * privileged, and every service account. Keycloak lists no service accounts, so besides those of the known clients this
 * looks at whoever holds a management role directly and whoever was given a role lately: both name accounts by id, a
 * service account of an unknown client included.
 */
@Component
class KeycloakPrivilegedAccounts implements PrivilegedAccountSource {

    private static final String MANAGEMENT_CLIENT = "realm-management";
    private static final ParameterizedTypeReference<RoleMappings> MAPPINGS = new ParameterizedTypeReference<>() {
    };

    private final SourceReader keycloak;
    private final KeycloakAccounts accounts;
    private final KeycloakRoleChanges roleChanges;
    private final KeycloakProperties properties;

    KeycloakPrivilegedAccounts(SourceReader keycloak, KeycloakAccounts accounts,
                               KeycloakRoleChanges roleChanges, KeycloakProperties properties) {
        this.keycloak = keycloak;
        this.accounts = accounts;
        this.roleChanges = roleChanges;
        this.properties = properties;
    }

    @Override
    public List<PrivilegedAccount> privilegedAccounts() {
        String managementClientId = managementClientId();
        return candidates(managementClientId).stream()
                .flatMap(user -> privileged(user, managementClientId)).toList();
    }

    /**
     * The management client's id, taken from this service's own rights. Without the permission to see that client
     * Keycloak answers with no mapping at all and status 200, and would do the same for a realm administrator.
     */
    private String managementClientId() {
        return keycloak.read(MAPPINGS, "/users/{id}/role-mappings", accounts.ownAccount().id())
                .map(RoleMappings::clientMappings)
                .map(mappings -> mappings.get(MANAGEMENT_CLIENT))
                .map(ClientMapping::id)
                .orElseThrow(() -> new SourceUnavailableException(UnavailableReason.OWN_RIGHTS_NOT_VISIBLE));
    }

    private List<User> candidates(String managementClientId) {
        SequencedMap<String, User> byId = new LinkedHashMap<>();
        Stream.of(accounts.people(), accounts.serviceAccounts(), directHolders(managementClientId))
                .flatMap(List::stream).forEach(user -> byId.putIfAbsent(user.id(), user));
        for (RoleChange change : roleChanges.recent()) {
            if (!byId.containsKey(change.accountId())) {
                accounts.byId(change.accountId()).ifPresent(user -> byId.put(user.id(), user));
            }
        }
        return List.copyOf(byId.values());
    }

    private List<User> directHolders(String managementClientId) {
        return keycloak.read(KeycloakAccounts.ROLES, "/clients/{client}/roles", managementClientId)
                .orElseThrow(KeycloakAccounts::unexpected).stream()
                .flatMap(role -> holdersOf(managementClientId, role).stream()).toList();
    }

    /** One page is far more than may ever hold a management role; whoever is beyond it is among the people. */
    private List<User> holdersOf(String managementClientId, Role role) {
        return keycloak.read(KeycloakAccounts.USERS, "/clients/{client}/roles/{role}/users?first=0&max={max}",
                managementClientId, role.name(), properties.pageSize()).orElse(List.of());
    }

    private Stream<PrivilegedAccount> privileged(User user, String managementClientId) {
        Set<String> realmRoles = new HashSet<>(accounts.realmRolesOf(user).orElse(Set.of()));
        List<Role> managementRoles = keycloak.read(KeycloakAccounts.ROLES,
                "/users/{id}/role-mappings/clients/{client}/composite", user.id(), managementClientId)
                .orElse(List.of());
        boolean privileged = user.kind() == AccountKind.SERVICE || !managementRoles.isEmpty()
                || realmRoles.stream().anyMatch(properties.privilegedRealmRoles()::contains);
        if (!privileged) {
            return Stream.empty();
        }
        realmRoles.removeAll(properties.ordinaryRealmRoles());
        managementRoles.forEach(role -> realmRoles.add(MANAGEMENT_CLIENT + "/" + role.name()));
        return Stream.of(new PrivilegedAccount(AccountSystem.KEYCLOAK, new Subject(user.id(), user.username()),
                user.enabled(), realmRoles, Map.of("kind", user.kind().name())));
    }

    /** Null without a client mapping, as Keycloak then leaves the field out. */
    record RoleMappings(Map<String, ClientMapping> clientMappings) {

        RoleMappings {
            clientMappings = clientMappings == null ? Map.of() : Map.copyOf(clientMappings);
        }
    }

    record ClientMapping(String id) {
    }
}
