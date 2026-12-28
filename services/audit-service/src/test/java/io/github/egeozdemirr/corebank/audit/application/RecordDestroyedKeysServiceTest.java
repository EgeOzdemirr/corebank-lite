package io.github.egeozdemirr.corebank.audit.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.support.FakePayloadKeys;
import io.github.egeozdemirr.corebank.audit.support.InMemoryAuditTrail;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class RecordDestroyedKeysServiceTest {

    /** The fake's service has key 1. */
    private static final int KEY_IT_HAS = 1;
    private static final int DESTROYED_KEY = 7;

    private final InMemoryAuditTrail trail = new InMemoryAuditTrail();
    private final FakePayloadKeys keys = new FakePayloadKeys();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-28T10:00:00Z"), ZoneOffset.UTC);
    private final RecordDestroyedKeysService service = new RecordDestroyedKeysService(trail, keys, keys,
            TestChain.recorder(trail, clock), (envelope, keyId, usage) -> "{}", clock);

    /** The id is outside the encrypted message, or destroying the next key would take the explanation with it. */
    @Test
    void aDestroyedKey_isOnRecord_withItsIdInTheEnvelope() {
        service.record(List.of(DESTROYED_KEY, DESTROYED_KEY));

        assertThat(trail.records()).singleElement().extracting(AuditRecord::envelope).satisfies(envelope -> {
            assertThat(envelope.eventType()).isEqualTo("AuditPayloadKeyDestroyed");
            assertThat(envelope.topic()).isEqualTo("local:audit-service");
            assertThat(envelope.correlationId()).isEqualTo("payload-key:7");
            assertThat(envelope.actorUserId()).isEqualTo("system:audit-payload-keys");
        });
    }

    @Test
    void aKeyThatIsOnRecord_isNotRecordedAgain() {
        keys.recordDestruction(DESTROYED_KEY, 1);

        service.record(List.of(DESTROYED_KEY));

        assertThat(trail.records()).isEmpty();
    }

    @Test
    void aKeyTheServiceStillHas_wasNotDestroyed() {
        assertThatThrownBy(() -> service.record(List.of(DESTROYED_KEY, KEY_IT_HAS)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Payload key 1");

        assertThat(trail.records()).as("nor is anything else recorded").isEmpty();
    }

    @Test
    void withoutADeclaration_nothingHappens() {
        service.record(List.of());

        assertThat(trail.records()).isEmpty();
    }
}
