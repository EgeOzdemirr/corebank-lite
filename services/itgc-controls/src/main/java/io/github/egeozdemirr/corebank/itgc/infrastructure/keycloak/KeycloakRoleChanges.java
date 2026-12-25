package io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak;

import io.github.egeozdemirr.corebank.itgc.application.RoleChangeLog;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.RoleChange;
import io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak.KeycloakAccounts.Role;
import io.github.egeozdemirr.corebank.itgc.infrastructure.source.SourceReader;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Role changes from Keycloak's administration events, which the realm keeps for 90 days (ADR-0012). */
@Component
class KeycloakRoleChanges implements RoleChangeLog {

    private static final ParameterizedTypeReference<List<AdminEvent>> EVENTS = new ParameterizedTypeReference<>() {
    };
    private static final TypeReference<List<Role>> ROLES = new TypeReference<>() {
    };
    private static final Pattern ACCOUNT_IN_PATH = Pattern.compile("users/([0-9a-f-]{36})/role-mappings/.*");
    private static final String GRANT = "CREATE";

    private final SourceReader keycloak;
    private final KeycloakProperties properties;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    KeycloakRoleChanges(SourceReader keycloak, KeycloakProperties properties, JsonMapper jsonMapper,
                        Clock clock) {
        this.keycloak = keycloak;
        this.properties = properties;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Override
    public List<RoleChange> recent() {
        long since = clock.instant().minus(properties.roleChangeWindow()).toEpochMilli();
        List<AdminEvent> events = new ArrayList<>();
        List<AdminEvent> page;
        do {
            page = keycloak.read(EVENTS, "/admin-events?resourceTypes=REALM_ROLE_MAPPING"
                            + "&resourceTypes=CLIENT_ROLE_MAPPING&dateFrom={since}&first={first}&max={max}",
                    since, events.size(), properties.pageSize()).orElseThrow(KeycloakAccounts::unexpected);
            events.addAll(page);
        } while (page.size() == properties.pageSize());
        // A group's role mapping has another path; whoever holds the role through it shows in the effective roles.
        return events.stream().filter(event -> ACCOUNT_IN_PATH.matcher(event.resourcePath()).matches())
                .map(this::toChange).toList();
    }

    private RoleChange toChange(AdminEvent event) {
        Matcher path = ACCOUNT_IN_PATH.matcher(event.resourcePath());
        if (!path.matches()) {
            throw KeycloakAccounts.unexpected();
        }
        return new RoleChange(event.id(), Instant.ofEpochMilli(event.time()),
                GRANT.equals(event.operationType()) ? RoleChange.Kind.GRANTED : RoleChange.Kind.REVOKED,
                event.authDetails().userId(), path.group(1), rolesIn(event));
    }

    private Set<String> rolesIn(AdminEvent event) {
        if (event.representation() == null) {
            return Set.of();
        }
        try {
            return KeycloakAccounts.namesOf(jsonMapper.readValue(event.representation(), ROLES));
        } catch (JacksonException unreadable) {
            throw new SourceUnavailableException(UnavailableReason.UNEXPECTED_ANSWER, unreadable);
        }
    }

    /** Only what the report shows; the address the change came from is not kept. */
    record AdminEvent(String id, long time, String operationType, String resourcePath, String representation,
                      AuthDetails authDetails) {
    }

    record AuthDetails(String userId) {
    }
}
