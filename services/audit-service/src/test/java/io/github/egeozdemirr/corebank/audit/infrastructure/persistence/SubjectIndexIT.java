package io.github.egeozdemirr.corebank.audit.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.audit.application.AuditChainRecorder;
import io.github.egeozdemirr.corebank.audit.application.BuildSubjectIndexService;
import io.github.egeozdemirr.corebank.audit.application.ErasedMessages;
import io.github.egeozdemirr.corebank.audit.application.IndexGenerationRecorder;
import io.github.egeozdemirr.corebank.audit.application.RecordAuditEventService;
import io.github.egeozdemirr.corebank.audit.application.RecordDestroyedKeysService;
import io.github.egeozdemirr.corebank.audit.application.SubjectIndexComparisonStep;
import io.github.egeozdemirr.corebank.audit.application.SubjectIndexFillStep;
import io.github.egeozdemirr.corebank.audit.application.VerifyAuditChainService;
import io.github.egeozdemirr.corebank.audit.application.VerifySubjectIndexService;
import io.github.egeozdemirr.corebank.audit.application.port.AuditChainHead;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailReader;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailWriter;
import io.github.egeozdemirr.corebank.audit.application.port.DestroyedKeyMessages;
import io.github.egeozdemirr.corebank.audit.application.port.PayloadEncryptor;
import io.github.egeozdemirr.corebank.audit.application.port.PayloadKeys;
import io.github.egeozdemirr.corebank.audit.application.port.SubjectIndexMessages;
import io.github.egeozdemirr.corebank.audit.application.port.SubjectReader;
import io.github.egeozdemirr.corebank.audit.domain.subject.Deviation;
import io.github.egeozdemirr.corebank.audit.domain.subject.GenerationReason;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexRequirements;
import io.github.egeozdemirr.corebank.audit.domain.subject.Subject;
import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.infrastructure.crypto.CryptoFixtures;
import io.github.egeozdemirr.corebank.audit.infrastructure.crypto.KeysetPayloadKeys;
import io.github.egeozdemirr.corebank.audit.infrastructure.crypto.SubjectTags;
import io.github.egeozdemirr.corebank.audit.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.audit.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import io.github.egeozdemirr.corebank.audit.support.TestKeys;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;

/** The index by subject in the real database (ADR-0039). Every test starts as on a trail from before the index. */
@SpringBootTest
@DirtiesContext
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class SubjectIndexIT {

    private static final int SUBJECTS_OF_A_TRANSFER = 3;
    private static final int PAGE_SIZE = 3;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private RecordAuditEventService recordAuditEventService;

    @Autowired
    private BuildSubjectIndexService buildSubjectIndexService;

    @Autowired
    private VerifyAuditChainService verifyAuditChainService;

    @Autowired
    private AuditChainHead chainHead;

    @Autowired
    private AuditTrailReader trail;

    @Autowired
    private AuditTrailWriter trailWriter;

    @Autowired
    private SubjectReader subjectReader;

    @Autowired
    private AuditChainRecorder chain;

    @Autowired
    private SubjectIndexMessages messages;

    @Autowired
    private Clock clock;

    /** What the service itself requires of an index. */
    @Autowired
    private IndexRequirements required;

    @Autowired
    private ErasedMessages erasedMessages;

    @Autowired
    private VerifySubjectIndexService verifySubjectIndexService;

    @Autowired
    private DestroyedKeyMessages destroyedKeyMessages;

    @BeforeEach
    void forgetTheIndex() {
        bypassingTriggers("TRUNCATE audit_record_subject, audit_record_unindexed, audit_subject_generation");
    }

    @Test
    void recordsFromBeforeAndAfterTheBuild_areFoundByTransferAndAccount() {
        UUID transfer = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        long before = recordTransfer(transfer, account);
        IntStream.range(0, 2 * PAGE_SIZE).forEach(other -> recordTransfer(UUID.randomUUID(), UUID.randomUUID()));

        buildSubjectIndexService.build();
        long after = recordTransfer(transfer, account);

        assertThat(recordsAbout(SubjectType.TRANSFER, transfer)).containsExactly(before, after);
        assertThat(recordsAbout(SubjectType.ACCOUNT, account)).containsExactly(before, after);
        assertThat(recordsAbout(SubjectType.CASE, transfer)).as("the type is part of the hash").isEmpty();
        assertThat(verifyAuditChainService.verify().isValid()).as("the build is a link like any other").isTrue();
    }

    /** Every record is either filled in or indexed when it is appended, whichever moment the build starts at. */
    @Test
    void recordsAppendedDuringABuild_areAllIndexedOnce() {
        int appenders = 4;
        int recordsEach = 25;
        UUID account = UUID.randomUUID();
        List<CompletableFuture<Void>> appending = IntStream.range(0, appenders)
                .mapToObj(appender -> CompletableFuture.runAsync(() -> IntStream.range(0, recordsEach)
                        .forEach(record -> recordTransfer(UUID.randomUUID(), account)))).toList();

        buildSubjectIndexService.build();
        appending.forEach(CompletableFuture::join);

        assertThat(recordsAbout(SubjectType.ACCOUNT, account)).hasSize(appenders * recordsEach);
    }

    @Test
    void aRequestedRebuild_bringsBackAHiddenRecord_andTheChainSaysSo() {
        UUID transfer = UUID.randomUUID();
        long hidden = recordTransfer(transfer, UUID.randomUUID());
        buildSubjectIndexService.build();
        bypassingTriggers("DELETE FROM audit_record_subject WHERE sequence_number = " + hidden);
        assertThat(recordsAbout(SubjectType.TRANSFER, transfer)).isEmpty();

        build(withRebuild(1), TestKeys.SUBJECT_INDEX_KEY);

        assertThat(recordsAbout(SubjectType.TRANSFER, transfer)).containsExactly(hidden);
        assertThat(lastMessage()).contains("\"reason\":\"REBUILD_REQUESTED\"",
                "\"missingBefore\":" + SUBJECTS_OF_A_TRANSFER, "\"unfoundedBefore\":0");
        assertThat(generationsWithRows()).as("the retired one's rows are gone").containsExactly(2);
    }

    @Test
    void anotherKey_startsANewGeneration_andTheChainSaysSo() {
        UUID transfer = UUID.randomUUID();
        long record = recordTransfer(transfer, UUID.randomUUID());
        buildSubjectIndexService.build();
        String otherKey = TestKeys.newKey();

        build(withRebuild(0), otherKey);

        assertThat(recordsAbout(SubjectType.TRANSFER, transfer, otherKey)).containsExactly(record);
        assertThat(recordsAbout(SubjectType.TRANSFER, transfer)).as("by the old key").isEmpty();
        assertThat(lastMessage()).contains("\"generation\":2", "\"reason\":\"KEY_CHANGED\"", "\"missingBefore\":null");
    }

    /** With its own key back, the first generation would answer again without the records in between. */
    @Test
    void aGenerationWithAnotherKey_isRetiredAsSoonAsTheNewOneStarts() {
        buildSubjectIndexService.build();
        JdbcIndexGenerations withOtherKey = new JdbcIndexGenerations(jdbcClient,
                CryptoFixtures.subjectTags(TestKeys.newKey()));

        withOtherKey.start(GenerationReason.KEY_CHANGED, withRebuild(0), 0, clock.instant());

        JdbcIndexGenerations withFirstKey = new JdbcIndexGenerations(jdbcClient,
                CryptoFixtures.subjectTags(TestKeys.SUBJECT_INDEX_KEY));
        assertThat(withFirstKey.active()).isEmpty();
        assertThat(withFirstKey.newest()).hasValueSatisfying(newest -> {
            assertThat(newest.number()).isEqualTo(2);
            assertThat(newest.currentKey()).isFalse();
        });
    }

    /** Otherwise the index could be replaced and emptied between two queries of one search. */
    @Test
    void anIndexThatIsBeingSearched_isReplacedAfterwards_andRecordsAreAppendedMeanwhile() {
        UUID transfer = UUID.randomUUID();
        long record = recordTransfer(transfer, UUID.randomUUID());
        buildSubjectIndexService.build();
        JdbcIndexGenerations generations = new JdbcIndexGenerations(jdbcClient,
                CryptoFixtures.subjectTags(TestKeys.SUBJECT_INDEX_KEY));

        IndexGeneration next = transactionTemplate.execute(status -> generations.start(
                GenerationReason.REBUILD_REQUESTED, withRebuild(1), 0, clock.instant()));

        CompletableFuture<Void> replacing = transactionTemplate.execute(status -> {
            assertThat(generations.holdActive()).isPresent();
            CompletableFuture<Void> started = CompletableFuture.runAsync(() -> transactionTemplate
                    .executeWithoutResult(other -> generations.activate(next, clock.instant())));
            CompletableFuture.runAsync(() -> recordTransfer(UUID.randomUUID(), UUID.randomUUID()))
                    .orTimeout(5, TimeUnit.SECONDS).join();
            assertThatThrownBy(() -> started.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
            assertThat(recordsAbout(SubjectType.TRANSFER, transfer)).containsExactly(record);
            return started;
        });

        assertThat(replacing).succeedsWithin(Duration.ofSeconds(5));
        assertThat(generations.active()).hasValueSatisfying(active ->
                assertThat(active.number()).isEqualTo(next.number()));
    }

    @Test
    void aHiddenRecord_andAnAddedOne_areFoundByTheCheck() {
        long hidden = recordTransfer(UUID.randomUUID(), UUID.randomUUID());
        IntStream.range(0, 2 * PAGE_SIZE).forEach(other -> recordTransfer(UUID.randomUUID(), UUID.randomUUID()));
        buildSubjectIndexService.build();
        assertThat(verifySubjectIndexService.verify()).hasValueSatisfying(verification -> {
            assertThat(verification.indexMatches()).isTrue();
            assertThat(verification.checkedRecords()).isEqualTo(trail.readHead().sequenceNumber());
        });

        long beyondTheChain = trail.readHead().sequenceNumber() + 1;
        bypassingTriggers("DELETE FROM audit_record_subject WHERE sequence_number = " + hidden);
        bypassingTriggers("INSERT INTO audit_record_subject SELECT generation, sha256('claim'), " + beyondTheChain
                + " FROM audit_subject_generation");

        assertThat(verifySubjectIndexService.verify()).hasValueSatisfying(verification -> {
            assertThat(verification.missing())
                    .isEqualTo(new Deviation(SUBJECTS_OF_A_TRANSFER, OptionalLong.of(hidden)));
            assertThat(verification.unfounded()).isEqualTo(new Deviation(1, OptionalLong.of(beyondTheChain)));
        });
    }

    /** Key 1 of the tests never encrypted; key 9 did, and is gone. */
    @Test
    void messagesOfALostKey_areUnreadable_untilItsDestructionIsOnRecord() {
        int lostKey = 9;
        UUID eventId = UUID.randomUUID();
        AuditedEvent event = new AuditedEvent(TestEvents.envelope(eventId, EventCatalog.TRANSFER_POSTED_V1), "{}");
        PayloadEncryptor withLostKey = CryptoFixtures.payloadEncryptor(lostKey + ":" + TestKeys.newKey());
        transactionTemplate.executeWithoutResult(status -> new AuditChainRecorder(chainHead, trailWriter, withLostKey,
                subjectReader, new JdbcSubjectIndex(jdbcClient, CryptoFixtures.subjectTags(TestKeys.SUBJECT_INDEX_KEY)),
                clock).append(event));
        long lost = sequenceNumberOf(eventId);
        buildSubjectIndexService.build();
        assertThat(verifySubjectIndexService.verify()).hasValueSatisfying(verification ->
                assertThat(verification.unreadable()).isEqualTo(new Deviation(1, OptionalLong.of(lost))));

        PayloadKeys payloadKeys = new KeysetPayloadKeys(CryptoFixtures.keys(TestKeys.PAYLOAD_KEYS));
        RecordDestroyedKeysService service = new RecordDestroyedKeysService(chainHead, payloadKeys,
                new JdbcDestroyedKeys(jdbcClient), chain, destroyedKeyMessages, clock);
        transactionTemplate.executeWithoutResult(status -> service.record(List.of(lostKey)));
        transactionTemplate.executeWithoutResult(status -> service.record(List.of(lostKey)));

        assertThat(lastMessage()).contains("\"keyId\":9", "\"records\":1", "\"newestRecordAt\":\"");
        assertThat(jdbcClient.sql("SELECT COUNT(*) FROM audit_record WHERE correlation_id = 'payload-key:9'")
                .query(Integer.class).single()).as("once, however often it is declared").isOne();
        assertThat(verifySubjectIndexService.verify()).hasValueSatisfying(verification -> {
            assertThat(verification.unreadable()).isEqualTo(Deviation.NONE);
            assertThat(verification.erased()).containsExactly(Map.entry(lostKey, 1L));
        });
        assertThat(verifyAuditChainService.verify().isValid()).as("the chain needs no key").isTrue();
    }

    /** A search has to be able to say how many records it may have missed. */
    @Test
    void aRecordWithAnUnknownSubject_isListedWithItsReason() {
        buildSubjectIndexService.build();
        UUID eventId = UUID.randomUUID();

        recordAuditEventService.record(new AuditedEvent(TestEvents.envelope(eventId),
                "{\"payload\":{\"transferId\":\"no id\"}}"));

        assertThat(jdbcClient.sql("SELECT reason FROM audit_record_unindexed WHERE sequence_number = :number")
                .param("number", sequenceNumberOf(eventId)).query(String.class).list()).containsExactly("INVALID_ID");
    }

    @Test
    void database_refusesToChangeTheIndexInUse() {
        recordTransfer(UUID.randomUUID(), UUID.randomUUID());
        buildSubjectIndexService.build();

        assertRefused("DELETE FROM audit_record_subject", "append-only until its generation is retired");
        assertRefused("UPDATE audit_record_subject SET sequence_number = 0", "append-only");
        assertRefused("TRUNCATE audit_record_subject", "append-only");
        assertRefused("TRUNCATE audit_record_unindexed", "append-only");
        assertRefused("DELETE FROM audit_subject_generation", "are kept");
        assertRefused("UPDATE audit_subject_generation SET reason = 'KEY_CHANGED'", "only moves forward");
        assertRefused("UPDATE audit_subject_generation SET filled_up_to = 0", "only moves forward");
        assertRefused("UPDATE audit_subject_generation SET activated_at = NULL", "only moves forward");
    }

    /** What the service requires once somebody asked for this rebuild. */
    private IndexRequirements withRebuild(int rebuildRequest) {
        return new IndexRequirements(required.rulesVersion(), rebuildRequest);
    }

    /** A build as the service would do it with these settings and this key. */
    private void build(IndexRequirements requirements, String key) {
        SubjectTags tags = CryptoFixtures.subjectTags(key);
        JdbcIndexGenerations generations = new JdbcIndexGenerations(jdbcClient, tags);
        SubjectIndexFillStep fillStep = new SubjectIndexFillStep(trail, subjectReader,
                new JdbcSubjectIndex(jdbcClient, tags), generations, PAGE_SIZE);
        BuildSubjectIndexService service = new BuildSubjectIndexService(new IndexGenerationRecorder(chainHead,
                generations, requirements, chain, messages, clock), fillStep,
                new SubjectIndexComparisonStep(trail, subjectReader, new JdbcSubjectIndex(jdbcClient, tags),
                        erasedMessages, PAGE_SIZE));
        transactionTemplate.executeWithoutResult(status -> service.build());
    }

    private long recordTransfer(UUID transferId, UUID sourceAccountId) {
        UUID eventId = UUID.randomUUID();
        recordAuditEventService.record(new AuditedEvent(
                TestEvents.envelope(eventId, EventCatalog.TRANSFER_POSTED_V1), """
                {"payload":{"transferId":"%s","sourceAccountId":"%s","targetAccountId":"%s"}}"""
                .formatted(transferId, sourceAccountId, UUID.randomUUID())));
        return sequenceNumberOf(eventId);
    }

    private long sequenceNumberOf(UUID eventId) {
        return jdbcClient.sql("SELECT sequence_number FROM audit_record WHERE event_id = :eventId")
                .param("eventId", eventId).query(Long.class).single();
    }

    private List<Long> recordsAbout(SubjectType type, UUID id) {
        return recordsAbout(type, id, TestKeys.SUBJECT_INDEX_KEY);
    }

    private List<Long> recordsAbout(SubjectType type, UUID id, String key) {
        return jdbcClient.sql("""
                        SELECT sequence_number
                        FROM audit_record_subject JOIN audit_subject_generation USING (generation)
                        WHERE activated_at IS NOT NULL AND retired_at IS NULL AND subject_tag = :tag
                        ORDER BY sequence_number
                        """)
                .param("tag", CryptoFixtures.subjectTags(key).of(new Subject(type, id))).query(Long.class).list();
    }

    private List<Integer> generationsWithRows() {
        return jdbcClient.sql("SELECT DISTINCT generation FROM audit_record_subject").query(Integer.class).list();
    }

    private String lastMessage() {
        return trail.readAfter(trail.readHead().sequenceNumber() - 1, 1).stream()
                .map(CryptoFixtures.storedMessages(TestKeys.PAYLOAD_KEYS)::plaintextOf).findFirst().orElseThrow();
    }

    private void assertRefused(String statement, String reason) {
        assertThatThrownBy(() -> jdbcClient.sql(statement).update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining(reason);
    }

    /** What an intruder with superuser rights can do: switch the triggers off for one transaction. */
    private void bypassingTriggers(String statement) {
        transactionTemplate.executeWithoutResult(status -> {
            jdbcClient.sql("SET LOCAL session_replication_role = replica").update();
            jdbcClient.sql(statement).update();
        });
    }
}
