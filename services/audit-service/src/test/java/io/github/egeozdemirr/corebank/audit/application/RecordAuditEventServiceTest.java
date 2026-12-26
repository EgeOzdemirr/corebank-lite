package io.github.egeozdemirr.corebank.audit.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHash;
import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import io.github.egeozdemirr.corebank.audit.domain.trail.HashFormat;
import io.github.egeozdemirr.corebank.audit.support.FakePayloadEncryptor;
import io.github.egeozdemirr.corebank.audit.support.InMemoryAuditTrail;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RecordAuditEventServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-04T10:00:00.000001Z");

    private final InMemoryAuditTrail trail = new InMemoryAuditTrail();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final RecordAuditEventService service = new RecordAuditEventService(trail,
            new AuditChainRecorder(trail, trail, new FakePayloadEncryptor(), clock), clock);

    @Test
    void record_appendsTheEventLinkedToTheChainHead() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        assertThat(service.record(TestEvents.event(first))).isEqualTo(RecordingOutcome.RECORDED);
        assertThat(service.record(TestEvents.event(second))).isEqualTo(RecordingOutcome.RECORDED);

        List<AuditRecord> records = trail.records();
        assertThat(records).extracting(record -> record.envelope().eventId()).containsExactly(first, second);
        assertThat(records.getFirst().previousHash()).isEqualTo(ChainHash.GENESIS);
        assertThat(records.get(1).previousHash()).isEqualTo(records.getFirst().hash());
        assertThat(records).allSatisfy(record -> {
            assertThat(record.recordedAt()).isEqualTo(NOW);
            assertThat(record.hashMatchesContent()).isTrue();
        });
        assertThat(trail.readHead()).isEqualTo(records.get(1).asHead());
    }

    /** The message is chained only in encrypted form, bound to its event (ADR-0014). */
    @Test
    void record_storesTheMessageEncryptedForItsEvent() {
        UUID eventId = UUID.randomUUID();
        AuditedEvent event = TestEvents.event(eventId);

        service.record(event);

        AuditRecord record = trail.records().getFirst();
        assertThat(record.envelope()).isEqualTo(event.envelope());
        assertThat(record.hashFormat()).isEqualTo(HashFormat.V2);
        EncryptedPayload stored = (EncryptedPayload) record.payload();
        assertThat(new String(stored.ciphertext(), StandardCharsets.UTF_8))
                .doesNotContain(TestEvents.PERSONAL_DATA_MARKER);
        assertThat(FakePayloadEncryptor.decrypt(eventId, stored)).isEqualTo(event.payload());
    }

    @Test
    void redeliveredEvent_isRecordedOnce() {
        UUID eventId = UUID.randomUUID();
        service.record(TestEvents.event(eventId));

        assertThat(service.record(TestEvents.event(eventId))).isEqualTo(RecordingOutcome.DUPLICATE);

        assertThat(trail.records()).hasSize(1);
        assertThat(trail.readHead().sequenceNumber()).isEqualTo(1);
    }
}
