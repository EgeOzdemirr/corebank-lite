package io.github.egeozdemirr.corebank.audit.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.application.port.MaskedMessageReader;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import io.github.egeozdemirr.corebank.audit.support.FakePayloadEncryptor;
import io.github.egeozdemirr.corebank.audit.support.InMemoryAuditTrail;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class ReadAuditRecordsServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");
    private static final String READER = "a1000000-0000-4000-8000-000000000008";
    private static final PageQuery FIRST_PAGE = new PageQuery(0, 10);
    /** Stands in for the masking reader: marks what it read, and cannot read a record listed as unreadable. */
    private static final String MASKED = "{\"masked\":true}";

    private final InMemoryAuditTrail trail = new InMemoryAuditTrail();
    private final RecordAuditEventService recorder = new RecordAuditEventService(trail, trail, trail,
            new FakePayloadEncryptor(), Clock.fixed(NOW, ZoneOffset.UTC));
    private long unreadableSequenceNumber = -1;
    private final MaskedMessageReader messageReader = record ->
            record.sequenceNumber() == unreadableSequenceNumber ? Optional.empty() : Optional.of(MASKED);
    private final ReadAuditRecordsService service = new ReadAuditRecordsService(trail, messageReader);

    @Test
    void records_areListedNewestFirstWithTheirMaskedMessage() {
        UUID first = record(EventCatalog.TRANSFER_REQUESTED_V1, "corr-1");
        UUID second = record(EventCatalog.TRANSFER_POSTED_V1, "corr-1");

        PageResult<AuditRecordView> page = service.read(AuditRecordFilter.EVERY_RECORD, FIRST_PAGE, READER);

        assertThat(page.items()).extracting(view -> view.record().envelope().eventId())
                .containsExactly(second, first);
        assertThat(page.items()).extracting(AuditRecordView::maskedMessage).containsOnly(MASKED);
        assertThat(page.totalItems()).isEqualTo(2);
    }

    @Test
    void filters_restrictByCorrelationIdAndEventType() {
        UUID requested = record(EventCatalog.TRANSFER_REQUESTED_V1, "corr-a");
        record(EventCatalog.TRANSFER_POSTED_V1, "corr-a");
        record(EventCatalog.TRANSFER_REQUESTED_V1, "corr-b");

        PageResult<AuditRecordView> page = service.read(
                new AuditRecordFilter("corr-a", EventCatalog.TRANSFER_REQUESTED_V1.eventType()), FIRST_PAGE, READER);

        assertThat(page.items()).extracting(view -> view.record().envelope().eventId()).containsExactly(requested);
        assertThat(service.read(new AuditRecordFilter("corr-a", null), FIRST_PAGE, READER).totalItems())
                .isEqualTo(2);
    }

    @Test
    void unreadableMessage_isListedWithoutAMessage() {
        record(EventCatalog.TRANSFER_REQUESTED_V1, "corr-1");
        unreadableSequenceNumber = 1;

        AuditRecordView view = service.read(AuditRecordFilter.EVERY_RECORD, FIRST_PAGE, READER).items().getFirst();

        assertThat(view.maskedMessageIfReadable()).isEmpty();
        assertThat(view.record().sequenceNumber()).isEqualTo(1);
    }

    @Test
    void paging_reportsTheTotal() {
        for (int index = 0; index < 3; index++) {
            record(EventCatalog.TRANSFER_POSTED_V1, "corr-" + index);
        }

        PageResult<AuditRecordView> second = service.read(AuditRecordFilter.EVERY_RECORD, new PageQuery(1, 2), READER);

        assertThat(second.items()).extracting(view -> view.record().sequenceNumber()).containsExactly(1L);
        assertThat(second.totalItems()).isEqualTo(3);
    }

    /** One line per read: who, which page and filter, how many; never an IBAN, a name or a message. */
    @Test
    void everyRead_leavesAnAccessLogLineWithoutContent(CapturedOutput output) {
        record(EventCatalog.TRANSFER_REQUESTED_V1, "corr-logged");

        service.read(new AuditRecordFilter("corr-logged", null), new PageQuery(0, 5), READER);

        assertThat(output.getAll()).contains("Audit records read: reader=" + READER
                + ", page=0, size=5, correlationId=corr-logged, eventType=any, returned=1");
        assertThat(output.getAll()).doesNotContain(TestEvents.PERSONAL_DATA_MARKER, MASKED);
    }

    private UUID record(EventCatalog definition, String correlationId) {
        UUID eventId = UUID.randomUUID();
        EventEnvelope envelope = new EventEnvelope(eventId, definition.eventType(), definition.schemaVersion(),
                definition.topic(), TestEvents.OCCURRED_AT, correlationId, TestEvents.ACTOR);
        recorder.record(new AuditedEvent(envelope, TestEvents.message(eventId, definition)));
        return eventId;
    }
}
