package io.github.egeozdemirr.corebank.audit.domain.identity;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A change of users, roles, groups, clients or the realm itself. What a user looked like after the change is not kept:
 * it is a name and an e-mail address.
 *
 * @param operation    CREATE, UPDATE, DELETE or ACTION
 * @param resourceType what was changed, such as USER or REALM_ROLE_MAPPING
 * @param resourcePath which one, by ids
 * @param roles        the roles given or taken away, if it was that
 * @param actorId      the administrator's account, or null
 * @param actorRealmId the realm that account belongs to: the realm's own staff or its administrators
 */
public record AdministrationEvent(UUID id, Instant occurredAt, String operation, String resourceType,
                                  String resourcePath, List<String> roles, String actorId, String actorRealmId)
        implements IdentityEvent {

    public AdministrationEvent {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(occurredAt, "occurredAt");
        operation = SafeText.code(Objects.requireNonNull(operation, "operation"));
        resourceType = SafeText.code(resourceType);
        resourcePath = SafeText.path(resourcePath);
        roles = List.copyOf(roles.stream().map(AdministrationEvent::nameOf).toList());
        actorId = SafeText.accountId(actorId);
        actorRealmId = SafeText.accountId(actorRealmId);
    }

    @Override
    public boolean isRecorded() {
        return true;
    }

    private static String nameOf(String role) {
        return role == null ? SafeText.WITHHELD : SafeText.code(role);
    }
}
