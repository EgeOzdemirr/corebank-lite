package io.github.egeozdemirr.corebank.audit.infrastructure.identity;

import io.github.egeozdemirr.corebank.audit.application.port.IdentityEvents;
import io.github.egeozdemirr.corebank.audit.domain.identity.AdministrationEvent;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEvent;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEventSource;
import io.github.egeozdemirr.corebank.audit.domain.identity.UserEvent;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The realm's login events and administration events (ADR-0012). The records below name every field that is read: IP
 * addresses, typed user names and what a user looked like after a change are in the answer and go no further.
 */
@Component
class KeycloakIdentityEvents implements IdentityEvents {

    private static final ParameterizedTypeReference<List<LoginEvent>> LOGIN_EVENTS =
            new ParameterizedTypeReference<>() {
            };
    private static final ParameterizedTypeReference<List<AdminEvent>> ADMIN_EVENTS =
            new ParameterizedTypeReference<>() {
            };
    private static final ParameterizedTypeReference<EventsConfig> CONFIG = new ParameterizedTypeReference<>() {
    };
    private static final TypeReference<List<Role>> ROLES = new TypeReference<>() {
    };
    private static final String PAGE = "?dateFrom={from}&direction=asc&max={max}";
    /** Without one of these the trail would lack logins, refusals or changed passwords, and look complete. */
    private static final Set<String> NEEDED_TYPES = Set.of("LOGIN", "LOGIN_ERROR", "LOGOUT", "CLIENT_LOGIN_ERROR",
            "CODE_TO_TOKEN_ERROR", "UPDATE_PASSWORD", "UPDATE_CREDENTIAL", "REMOVE_CREDENTIAL", "IMPERSONATE",
            "USER_DISABLED_BY_TEMPORARY_LOCKOUT", "USER_DISABLED_BY_PERMANENT_LOCKOUT");
    private static final String ROLE_MAPPING = "_ROLE_MAPPING";
    /** One representation nobody can read must not keep every later event out of the trail. */
    private static final List<String> UNREADABLE = List.of("unreadable");

    private final KeycloakAdminReader keycloak;
    private final JsonMapper jsonMapper;

    KeycloakIdentityEvents(KeycloakAdminReader keycloak, JsonMapper jsonMapper) {
        this.keycloak = keycloak;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public boolean areRecorded(IdentityEventSource source) {
        EventsConfig config = keycloak.read(CONFIG, "/events/config");
        return switch (source) {
            case USERS -> config.eventsEnabled() && config.enabledEventTypes().containsAll(NEEDED_TYPES);
            case ADMINISTRATION -> config.adminEventsEnabled() && config.adminEventsDetailsEnabled();
        };
    }

    @Override
    public List<IdentityEvent> readFrom(IdentityEventSource source, Instant from, int limit) {
        long since = from.toEpochMilli();
        return switch (source) {
            case USERS -> keycloak.read(LOGIN_EVENTS, "/events" + PAGE, since, limit).stream()
                    .map(KeycloakIdentityEvents::toUserEvent).toList();
            case ADMINISTRATION -> keycloak.read(ADMIN_EVENTS, "/admin-events" + PAGE, since, limit).stream()
                    .map(this::toAdministrationEvent).toList();
        };
    }

    private static IdentityEvent toUserEvent(LoginEvent event) {
        return new UserEvent(event.id(), Instant.ofEpochMilli(event.time()), event.type(), event.error(),
                event.clientId(), event.userId());
    }

    private IdentityEvent toAdministrationEvent(AdminEvent event) {
        AuthDetails by = event.authDetails() == null ? new AuthDetails(null, null) : event.authDetails();
        return new AdministrationEvent(event.id(), Instant.ofEpochMilli(event.time()), event.operationType(),
                event.resourceType(), event.resourcePath(), rolesIn(event), by.userId(), by.realmId());
    }

    /** Read only where the representation is a list of roles; elsewhere it describes a person or a client. */
    private List<String> rolesIn(AdminEvent event) {
        if (event.resourceType() == null || !event.resourceType().endsWith(ROLE_MAPPING)
                || event.representation() == null) {
            return List.of();
        }
        try {
            return jsonMapper.readValue(event.representation(), ROLES).stream().map(Role::name).toList();
        } catch (JacksonException notRoles) {
            return UNREADABLE;
        }
    }

    record EventsConfig(boolean eventsEnabled, List<String> enabledEventTypes, boolean adminEventsEnabled,
                        boolean adminEventsDetailsEnabled) {

        EventsConfig {
            enabledEventTypes = enabledEventTypes == null ? List.of() : List.copyOf(enabledEventTypes);
        }
    }

    record LoginEvent(UUID id, long time, String type, String error, String clientId, String userId) {
    }

    record AdminEvent(UUID id, long time, String operationType, String resourceType, String resourcePath,
                      String representation, AuthDetails authDetails) {
    }

    record AuthDetails(String userId, String realmId) {
    }

    record Role(String name) {
    }
}
