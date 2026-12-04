package io.github.egeozdemirr.corebank.audit.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHash;
import io.github.egeozdemirr.corebank.audit.support.InMemoryAuditTrail;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RecordAuditEventServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-04T10:00:00.000001Z");

    private final InMemoryAuditTrail trail = new InMemoryAuditTrail();
    private final RecordAuditEventService service = new RecordAuditEventService(trail, trail, trail,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void record_appendsTheEventLinkedToTheChainHead() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        assertThat(service.record(TestEvents.event(first))).isEqualTo(RecordingOutcome.RECORDED);
        assertThat(service.record(TestEvents.event(second))).isEqualTo(RecordingOutcome.RECORDED);

        List<AuditRecord> records = trail.records();
        assertThat(records).extracting(record -> record.event().eventId()).containsExactly(first, second);
        assertThat(records.getFirst().previousHash()).isEqualTo(ChainHash.GENESIS);
        assertThat(records.get(1).previousHash()).isEqualTo(records.getFirst().hash());
        assertThat(records).allSatisfy(record -> {
            assertThat(record.recordedAt()).isEqualTo(NOW);
            assertThat(record.hashMatchesContent()).isTrue();
        });
        assertThat(trail.readHead()).isEqualTo(records.get(1).asHead());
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
