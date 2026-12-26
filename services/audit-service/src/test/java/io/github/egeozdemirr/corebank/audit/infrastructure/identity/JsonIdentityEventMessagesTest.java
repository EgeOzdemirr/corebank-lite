package io.github.egeozdemirr.corebank.audit.infrastructure.identity;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.domain.identity.AdministrationEvent;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEventSource;
import io.github.egeozdemirr.corebank.audit.domain.identity.MissingEvents;
import io.github.egeozdemirr.corebank.audit.domain.identity.MissingEvents.Reason;
import io.github.egeozdemirr.corebank.audit.domain.identity.UserEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class JsonIdentityEventMessagesTest {

    private static final Instant AT = Instant.parse("2026-12-27T09:00:00Z");
    private static final UUID EVENT = UUID.fromString("2ed6977f-8992-4f1c-ab0c-2d7cfde127c0");
    private static final String ACCOUNT = "a1000000-0000-4000-8000-000000000008";

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final JsonIdentityEventMessages messages = new JsonIdentityEventMessages(jsonMapper);

    @Test
    void aLogin() {
        String message = messages.messageOf(envelope("IdentityUserEvent"),
                new UserEvent(EVENT, AT, "LOGIN", null, "corebank-panel", ACCOUNT));

        assertThat(jsonMapper.readTree(message)).isEqualTo(jsonMapper.readTree("""
                {"eventId":"2ed6977f-8992-4f1c-ab0c-2d7cfde127c0","eventType":"IdentityUserEvent","schemaVersion":1,
                 "occurredAt":"2026-12-27T09:00:00Z","correlationId":"a-correlation","actorUserId":"an-actor",
                 "payload":{"type":"LOGIN","error":null,"clientId":"corebank-panel"}}"""));
    }

    @Test
    void aGrantedRole() {
        String message = messages.messageOf(envelope("IdentityAdministrationEvent"), new AdministrationEvent(EVENT,
                AT, "CREATE", "REALM_ROLE_MAPPING", "users/" + ACCOUNT, List.of("AUDIT_READ"), ACCOUNT, null));

        assertThat(jsonMapper.readTree(message).path("payload")).isEqualTo(jsonMapper.readTree("""
                {"operation":"CREATE","resourceType":"REALM_ROLE_MAPPING",
                 "resourcePath":"users/a1000000-0000-4000-8000-000000000008","actorRealmId":null,
                 "roles":["AUDIT_READ"]}"""));
    }

    @Test
    void aGapThatIsStillOpen() {
        String message = messages.messageOf(envelope("IdentityEventsMissing"),
                new MissingEvents(IdentityEventSource.USERS, Reason.RECORDING_OFF, AT, null));

        assertThat(jsonMapper.readTree(message).path("payload")).isEqualTo(jsonMapper.readTree("""
                {"source":"USERS","reason":"RECORDING_OFF","from":"2026-12-27T09:00:00Z","until":null}"""));
    }

    private static EventEnvelope envelope(String eventType) {
        return new EventEnvelope(EVENT, eventType, 1, "keycloak:corebank/events", AT, "a-correlation", "an-actor");
    }
}
