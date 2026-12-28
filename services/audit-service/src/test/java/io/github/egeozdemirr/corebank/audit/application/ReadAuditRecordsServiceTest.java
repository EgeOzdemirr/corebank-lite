package io.github.egeozdemirr.corebank.audit.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailReadMessages;
import io.github.egeozdemirr.corebank.audit.application.port.MaskedMessageReader;
import io.github.egeozdemirr.corebank.audit.domain.subject.GenerationReason;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexRequirements;
import io.github.egeozdemirr.corebank.audit.domain.subject.RecordSubjects;
import io.github.egeozdemirr.corebank.audit.domain.subject.Subject;
import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType;
import io.github.egeozdemirr.corebank.audit.domain.subject.UnindexedReason;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import io.github.egeozdemirr.corebank.audit.domain.viewing.ReadReason;
import io.github.egeozdemirr.corebank.audit.support.FakePayloadEncryptor;
import io.github.egeozdemirr.corebank.audit.support.FakeSubjectReader;
import io.github.egeozdemirr.corebank.audit.support.InMemoryAuditTrail;
import io.github.egeozdemirr.corebank.audit.support.InMemorySubjectIndex;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReadAuditRecordsServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");
    private static final AuditReader READER = new AuditReader("a1000000-0000-4000-8000-000000000008",
            ReadReason.AUDIT_SAMPLING, "corr-of-the-read");
    private static final PageQuery FIRST_PAGE = new PageQuery(0, 10);
    private static final IndexRequirements REQUIREMENTS = new IndexRequirements(2, 0);
    private static final Subject A_CASE = new Subject(SubjectType.CASE, UUID.randomUUID());
    private static final AuditRecordFilter ABOUT_THE_CASE = new AuditRecordFilter(null, null, A_CASE);
    /** Stands in for the masking reader: marks what it read, and cannot read a record listed as unreadable. */
    private static final String MASKED = "{\"masked\":true}";

    private final InMemoryAuditTrail trail = new InMemoryAuditTrail();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final InMemorySubjectIndex index = new InMemorySubjectIndex();
    private final FakeSubjectReader subjects = new FakeSubjectReader();
    private final AuditChainRecorder chain =
            new AuditChainRecorder(trail, trail, new FakePayloadEncryptor(), subjects, index, clock);
    private final RecordAuditEventService recorder = new RecordAuditEventService(trail, chain, clock);
    private long unreadableSequenceNumber = -1;
    private final MaskedMessageReader messageReader = record ->
            record.sequenceNumber() == unreadableSequenceNumber ? Optional.empty() : Optional.of(MASKED);
    private final ReadAuditRecordsService service = serviceWriting((envelope, read) -> read.toString());

    @Test
    void records_areListedNewestFirstWithTheirMaskedMessage() {
        UUID first = record(EventCatalog.TRANSFER_REQUESTED_V1, "corr-1");
        UUID second = record(EventCatalog.TRANSFER_POSTED_V1, "corr-1");

        PageResult<AuditRecordView> page = read(AuditRecordFilter.EVERY_RECORD, FIRST_PAGE).page();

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

        PageResult<AuditRecordView> page = read(
                new AuditRecordFilter("corr-a", EventCatalog.TRANSFER_REQUESTED_V1.eventType(), null), FIRST_PAGE)
                .page();

        assertThat(page.items()).extracting(view -> view.record().envelope().eventId()).containsExactly(requested);
        assertThat(read(new AuditRecordFilter("corr-a", null, null), FIRST_PAGE).page().totalItems()).isEqualTo(2);
    }

    @Test
    void unreadableMessage_isListedWithoutAMessage() {
        record(EventCatalog.TRANSFER_REQUESTED_V1, "corr-1");
        unreadableSequenceNumber = 1;

        AuditRecordView view = read(AuditRecordFilter.EVERY_RECORD, FIRST_PAGE).page().items().getFirst();

        assertThat(view.maskedMessageIfReadable()).isEmpty();
        assertThat(view.record().sequenceNumber()).isEqualTo(1);
    }

    /** The first page's read is a record itself, and so is whatever happens meanwhile: neither shifts the next page. */
    @Test
    void laterPages_areCutFromTheListTheFirstPageBegan() {
        for (int index = 0; index < 3; index++) {
            record(EventCatalog.TRANSFER_POSTED_V1, "corr-" + index);
        }

        AuditRecordList first = read(AuditRecordFilter.EVERY_RECORD, new PageQuery(0, 2));
        record(EventCatalog.TRANSFER_POSTED_V1, "corr-meanwhile");
        AuditRecordList second = service.read(new AuditRecordQuery(AuditRecordFilter.EVERY_RECORD,
                new PageQuery(1, 2), OptionalLong.of(first.upTo())), READER);

        assertThat(first.upTo()).isEqualTo(3);
        assertThat(first.page().items()).extracting(view -> view.record().sequenceNumber()).containsExactly(3L, 2L);
        assertThat(second.page().items()).extracting(view -> view.record().sequenceNumber()).containsExactly(1L);
        assertThat(second.page().totalItems()).isEqualTo(3);
        assertThat(second.upTo()).isEqualTo(3);
    }

    @Test
    void aListBeyondTheNewestRecord_endsWithIt() {
        record(EventCatalog.TRANSFER_POSTED_V1, "corr-1");

        AuditRecordList list = service.read(new AuditRecordQuery(AuditRecordFilter.EVERY_RECORD, FIRST_PAGE,
                OptionalLong.of(Long.MAX_VALUE)), READER);

        assertThat(list.upTo()).isEqualTo(1);
    }

    /** Who, why, which filter and page, how many; the message goes into the chain encrypted, like any other. */
    @Test
    void everyRead_isARecordOfTheChain() {
        record(EventCatalog.TRANSFER_REQUESTED_V1, "corr-read");

        read(new AuditRecordFilter("corr-read", null, null), new PageQuery(0, 5));

        AuditRecord recorded = trail.records().getLast();
        EventEnvelope envelope = recorded.envelope();
        assertThat(recorded.sequenceNumber()).isEqualTo(2);
        assertThat(recorded.hashMatchesContent()).isTrue();
        assertThat(envelope.eventType()).isEqualTo("AuditRecordsRead");
        assertThat(envelope.topic()).as("no topic carries it").isEqualTo("local:audit-service");
        assertThat(envelope.actorUserId()).isEqualTo(READER.userId());
        assertThat(envelope.correlationId()).isEqualTo("corr-of-the-read");
        assertThat(envelope.occurredAt()).isEqualTo(NOW);
        assertThat(FakePayloadEncryptor.decrypt(envelope.eventId(), (EncryptedPayload) recorded.payload()))
                .isEqualTo(new AuditTrailRead(ReadReason.AUDIT_SAMPLING, new AuditRecordFilter("corr-read", null, null),
                        new PageQuery(0, 5), 1, 1, 1).toString());
    }

    /** No record, no answer: a read the trail would never show must not happen. */
    @Test
    void readThatCannotBeRecorded_isNotAnswered() {
        record(EventCatalog.TRANSFER_REQUESTED_V1, "corr-1");
        ReadAuditRecordsService failing = serviceWriting((envelope, read) -> {
            throw new IllegalStateException("not recorded");
        });
        AuditRecordQuery query = new AuditRecordQuery(AuditRecordFilter.EVERY_RECORD, FIRST_PAGE,
                OptionalLong.empty());

        assertThatThrownBy(() -> failing.read(query, READER)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aSearchBySubject_findsWhatIsAboutIt_togetherWithTheOtherFilters() {
        buildIndex(REQUIREMENTS);
        UUID requested = recordAbout(EventCatalog.TRANSFER_REQUESTED_V1, RecordSubjects.all(Set.of(A_CASE)));
        UUID posted = recordAbout(EventCatalog.TRANSFER_POSTED_V1, RecordSubjects.all(Set.of(A_CASE)));
        record(EventCatalog.TRANSFER_POSTED_V1, "corr-other");

        assertThat(read(ABOUT_THE_CASE, FIRST_PAGE).page().items())
                .extracting(view -> view.record().envelope().eventId()).containsExactly(posted, requested);
        assertThat(read(new AuditRecordFilter(null, EventCatalog.TRANSFER_REQUESTED_V1.eventType(), A_CASE),
                FIRST_PAGE).page().items())
                .extracting(view -> view.record().envelope().eventId()).containsExactly(requested);
    }

    /** What a search may have missed, up to the end of its list; any other list misses nothing. */
    @Test
    void aSearchBySubject_saysHowManyRecordsAreNotFullyIndexed() {
        buildIndex(REQUIREMENTS);
        recordAbout(EventCatalog.TRANSFER_POSTED_V1, RecordSubjects.unknown(UnindexedReason.UNREADABLE));
        AuditRecordList first = read(ABOUT_THE_CASE, FIRST_PAGE);
        recordAbout(EventCatalog.TRANSFER_POSTED_V1, RecordSubjects.unknown(UnindexedReason.UNREADABLE));

        AuditRecordList sameList = service.read(new AuditRecordQuery(ABOUT_THE_CASE, FIRST_PAGE,
                OptionalLong.of(first.upTo())), READER);

        assertThat(first.unindexedRecords()).hasValue(1);
        assertThat(sameList.unindexedRecords()).hasValue(1);
        assertThat(read(ABOUT_THE_CASE, FIRST_PAGE).unindexedRecords()).hasValue(2);
        assertThat(read(AuditRecordFilter.EVERY_RECORD, FIRST_PAGE).unindexedRecords()).isEmpty();
    }

    /** An empty list would say that nobody looked at the case. */
    @Test
    void withoutAUsableIndex_aSearchBySubjectIsRefused_andAnyOtherListIsNot() {
        record(EventCatalog.TRANSFER_POSTED_V1, "corr-1");
        assertSearchIsRefused();

        buildIndex(new IndexRequirements(1, 0));
        assertSearchIsRefused();

        buildIndex(REQUIREMENTS);
        index.changeKey("another key");
        assertSearchIsRefused();
        assertThat(trail.records()).as("nothing was shown, so nothing is recorded").hasSize(1);
        assertThat(read(AuditRecordFilter.EVERY_RECORD, FIRST_PAGE).page().items()).hasSize(1);
    }

    private void assertSearchIsRefused() {
        assertThatThrownBy(() -> read(ABOUT_THE_CASE, FIRST_PAGE))
                .isInstanceOf(SubjectIndexNotBuiltException.class);
    }

    private void buildIndex(IndexRequirements requirements) {
        trail.searchThrough(index);
        index.activate(index.start(GenerationReason.INITIAL, requirements, 0, NOW), NOW);
    }

    private ReadAuditRecordsService serviceWriting(AuditTrailReadMessages messages) {
        return new ReadAuditRecordsService(new ListAuditRecordsStep(trail, trail, index, REQUIREMENTS),
                messageReader, messages, chain, clock);
    }

    private AuditRecordList read(AuditRecordFilter filter, PageQuery page) {
        return service.read(new AuditRecordQuery(filter, page, OptionalLong.empty()), READER);
    }

    private UUID record(EventCatalog definition, String correlationId) {
        return record(UUID.randomUUID(), definition, correlationId);
    }

    private UUID recordAbout(EventCatalog definition, RecordSubjects about) {
        UUID eventId = UUID.randomUUID();
        subjects.put(eventId, about);
        return record(eventId, definition, "corr-about");
    }

    private UUID record(UUID eventId, EventCatalog definition, String correlationId) {
        EventEnvelope envelope = new EventEnvelope(eventId, definition.eventType(), definition.schemaVersion(),
                definition.topic(), TestEvents.OCCURRED_AT, correlationId, TestEvents.ACTOR);
        recorder.record(new AuditedEvent(envelope, TestEvents.message(eventId, definition)));
        return eventId;
    }
}
