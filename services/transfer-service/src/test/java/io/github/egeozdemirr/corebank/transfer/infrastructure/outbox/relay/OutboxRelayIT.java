package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay;

import static io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay.TopicReader.eventIdsByKey;
import static io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay.TopicReader.header;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.BENEFICIARY_NAME;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.NOW;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.POLICY;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.SOURCE_IBAN;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.TARGET_IBAN;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferEventPublisher;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferEvent;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.FieldProtectionException;
import io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring.RunOutcome;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.json.JsonMapper;

/** The relay against real PostgreSQL and Kafka: outages, ordering, contracts and cleanup (ADR-0007). */
@RelayIntegrationTest
class OutboxRelayIT {

    private static final int EVENTS_PER_KEY = 10;
    /** Room for a slow test between reading the clock and the gauge reading it again. */
    private static final long SLOW_TEST_SECONDS = 5;

    /** How Spring Kafka's logging producer listener prints message contents. */
    private static final String PAYLOAD_IN_LOG = "payload='";

    @Autowired
    private OutboxRelay relay;

    @Autowired
    private OutboxCleanup cleanup;

    @Autowired
    private OutboxBacklogMetrics backlog;

    @Autowired
    private TransferEventPublisher publisher;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private KafkaContainer kafka;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private Clock clock;

    @Autowired
    private FieldCipher cipher;

    private OutboxRows rows;
    private TopicReader reader;

    @BeforeEach
    void setUp() {
        rows = new OutboxRows(jdbcClient, cipher);
        reader = new TopicReader(kafka.getBootstrapServers());
    }

    /** The backlog age is that of the oldest waiting event, and zero once the relay has published everything. */
    /**
     * The relay hands the event to Kafka in the trace of the request that wrote it, not in its own (ADR-0019); a Kafka
     * template with observation on would replace the header with the relay's trace.
     */
    @Test
    void tracedEvent_isPublishedWithTheTraceParentItWasWrittenIn() {
        String traceParent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        String key = newKey();
        rows.addUnpublishedTraced(key, traceParent);

        relay.relayBacklog();

        assertThat(header(reader.readKeys(OutboxRows.TOPIC, Set.of(key), 1).getFirst(), "traceparent"))
                .isEqualTo(traceParent);
    }

    @Test
    void backlogAge_isTheAgeOfTheOldestUnpublishedEvent() {
        relay.relayBacklog();
        assertThat(backlog.oldestUnpublishedAgeSeconds()).isZero();

        rows.addUnpublished(newKey());
        long expected = Duration.between(OutboxRows.OCCURRED_AT, clock.instant()).toSeconds();

        assertThat(backlog.oldestUnpublishedAgeSeconds()).isBetween(expected, expected + SLOW_TEST_SECONDS);
        relay.relayBacklog();
        assertThat(backlog.oldestUnpublishedAgeSeconds()).isZero();
    }

    /** The runs while Kafka is down fail in the job metrics, although the relay itself handles the error (ADR-0018). */
    @Test
    void eventsWrittenWhileKafkaIsDown_accumulateAndArriveInOrderOnceItIsBack() {
        rows.addUnpublished(newKey());
        relay.relayBacklog();
        List<String> keys = List.of(newKey(), newKey(), newKey());
        Map<String, List<UUID>> written = new LinkedHashMap<>();

        pause(kafka);
        try {
            for (int round = 0; round < EVENTS_PER_KEY; round++) {
                keys.forEach(key -> written.computeIfAbsent(key, any -> new ArrayList<>())
                        .add(rows.addUnpublished(key)));
            }
            assertThat(relay.relayBacklog()).isEqualTo(RunOutcome.FAILED);
            assertThat(rows.countUnpublished(allOf(written))).isEqualTo(keys.size() * EVENTS_PER_KEY);
        } finally {
            unpause(kafka);
        }

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
            relay.relayBacklog();
            assertThat(rows.countUnpublished(allOf(written))).isZero();
        });
        assertThat(relay.relayBacklog()).isEqualTo(RunOutcome.SUCCEEDED);
        Map<String, List<UUID>> delivered = eventIdsByKey(
                reader.readKeys(OutboxRows.TOPIC, Set.copyOf(keys), keys.size() * EVENTS_PER_KEY));
        // At least once: a duplicate may appear if an acknowledgement was lost, but never ahead of its predecessors.
        keys.forEach(key -> assertThat(firstOccurrences(delivered.get(key)))
                .containsExactlyElementsOf(written.get(key)));
    }

    /**
     * Spring Kafka's default producer listener logs the whole message on a failed send; transfer events carry both
     * IBANs and the beneficiary name, which the listener in OutboxRelayConfig must keep out of the log.
     */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void failedSends_logNoPersonalData(CapturedOutput output) {
        Transfer transfer = Transfer.request(TransferId.newId(), order("100.00"), POLICY, NOW);
        pause(kafka);
        try {
            publishAll(transfer);
            relay.relayBacklog();
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(output)
                    .contains("Exception thrown when sending a message")
                    .contains("errorType="));
        } finally {
            unpause(kafka);
        }

        // The listener cuts contents after 100 characters, so the personal data alone could slip past a check that
        // looks only for it: no message contents may be logged at all.
        assertThat(output).doesNotContain(PAYLOAD_IN_LOG)
                .doesNotContain(transfer.order().beneficiaryName().value())
                .doesNotContain(SOURCE_IBAN)
                .doesNotContain(TARGET_IBAN);
        String partitionKey = transfer.order().source().accountId().toString();
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
            relay.relayBacklog();
            assertThat(jdbcClient.sql("SELECT COUNT(*) FROM outbox_event WHERE published_at IS NULL "
                    + "AND partition_key = :key").param("key", partitionKey).query(Long.class).single())
                    .isZero();
        });
    }

    @Test
    void eventHeldByAnotherInstance_holdsBackTheRestOfItsKeyButNoOtherKey() throws Exception {
        String heldKey = newKey();
        String freeKey = newKey();
        UUID held = rows.addUnpublished(heldKey);
        UUID behindHeld = rows.addUnpublished(heldKey);
        UUID free = rows.addUnpublished(freeKey);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService otherInstance = Executors.newSingleThreadExecutor();

        Future<?> holder = otherInstance.submit(() -> transactionTemplate.executeWithoutResult(status -> {
            jdbcClient.sql("SELECT id FROM outbox_event WHERE id = :id FOR UPDATE").param("id", held)
                    .query(UUID.class).single();
            locked.countDown();
            awaitQuietly(release);
        }));
        try {
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            relay.relayBacklog();

            assertThat(rows.countUnpublished(List.of(free))).isZero();
            assertThat(rows.countUnpublished(List.of(held, behindHeld))).isEqualTo(2);
        } finally {
            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
            otherInstance.shutdown();
        }

        relay.relayBacklog();
        assertThat(rows.countUnpublished(List.of(held, behindHeld))).isZero();
        assertThat(eventIdsByKey(reader.readKeys(OutboxRows.TOPIC, Set.of(heldKey), 2)).get(heldKey))
                .containsExactly(held, behindHeld);
    }

    /**
     * Each event goes to its own versioned topic, keyed by the source account and valid against its schema. The
     * outbox rows are encrypted (ADR-0014), the relay decrypts them, and the topics get the contract in plaintext: a
     * known limit until Kafka is secured in week 6.
     */
    @Test
    void postedTransfer_isEncryptedInTheOutboxAndReachesEveryTopicAsAValidContractKeyedByTheSourceAccount() {
        Transfer transfer = Transfer.request(TransferId.newId(), order("100.00"), POLICY, NOW);
        transfer.markPosted(NOW.plusSeconds(1));
        publishAll(transfer);
        assertThat(jdbcClient.sql("""
                        SELECT COUNT(*) FROM outbox_event
                         WHERE aggregate_id = :id
                           AND position(convert_to(:name, 'UTF8') IN payload_ciphertext) = 0
                           AND position(convert_to(:iban, 'UTF8') IN payload_ciphertext) = 0
                        """)
                .param("id", transfer.id().value()).param("name", BENEFICIARY_NAME).param("iban", TARGET_IBAN)
                .query(Long.class).single()).isEqualTo(3L);

        relay.relayBacklog();

        String partitionKey = transfer.order().source().accountId().toString();
        for (EventCatalog definition : List.of(EventCatalog.TRANSFER_REQUESTED_V1,
                EventCatalog.TRANSFER_APPROVED_V1, EventCatalog.TRANSFER_POSTED_V1)) {
            ConsumerRecord<String, String> message = reader.readKeys(definition.topic(), Set.of(partitionKey), 1)
                    .getFirst();
            assertThat(new ContractSchemaValidator().validate(definition, message.value())).isEmpty();
            assertThat(header(message, KafkaOrderedSender.EVENT_TYPE_HEADER)).isEqualTo(definition.eventType());
            assertThat(header(message, KafkaOrderedSender.SCHEMA_VERSION_HEADER)).isEqualTo("1");
            assertThat(jsonMapper.readTree(message.value()).get("eventId").asString())
                    .isEqualTo(header(message, KafkaOrderedSender.EVENT_ID_HEADER));
            assertThat(jsonMapper.readTree(message.value()).get("payload").get("beneficiaryName").asString())
                    .isEqualTo(BENEFICIARY_NAME);
        }
    }

    /**
     * A row that cannot be decrypted is never skipped (ADR-0010): the round fails and rolls back, the row stays
     * unpublished, and the error names the row, not its contents.
     */
    @Test
    void rowWithAnotherRowsCiphertext_isNeitherPublishedNorSkipped() {
        String partitionKey = newKey();
        UUID moved = rows.addUnpublishedWithCiphertextOf(UUID.randomUUID(), partitionKey);
        try {
            assertThatThrownBy(relay::relayBacklog)
                    .isInstanceOf(FieldProtectionException.class)
                    .hasMessageContaining("outbox_event.payload of row " + moved)
                    .hasMessageNotContaining("marker");
            assertThat(rows.countUnpublished(List.of(moved))).isEqualTo(1);
        } finally {
            rows.delete(moved);
        }
        relay.relayBacklog();
    }

    @Test
    void cleanup_deletesOnlyPublishedRowsOlderThanTheRetention() {
        Instant now = clock.instant();
        String partitionKey = newKey();
        UUID expired = rows.addPublished(partitionKey, now.minus(Duration.ofDays(8)));
        UUID recent = rows.addPublished(partitionKey, now.minus(Duration.ofDays(1)));
        UUID waiting = rows.addUnpublished(newKey());

        cleanup.deleteExpired();

        assertThat(rows.exists(expired)).isFalse();
        assertThat(rows.exists(recent)).isTrue();
        assertThat(rows.exists(waiting)).isTrue();
        relay.relayBacklog();
    }

    private void publishAll(Transfer transfer) {
        List<TransferEvent> events = transfer.pullEvents();
        transactionTemplate.executeWithoutResult(status -> events.forEach(publisher::publish));
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }

    private static List<UUID> allOf(Map<String, List<UUID>> idsByKey) {
        return idsByKey.values().stream().flatMap(List::stream).toList();
    }

    private static List<UUID> firstOccurrences(List<UUID> ids) {
        return List.copyOf(new LinkedHashSet<>(ids));
    }

    private static void pause(KafkaContainer container) {
        container.getDockerClient().pauseContainerCmd(container.getContainerId()).exec();
    }

    private static void unpause(KafkaContainer container) {
        container.getDockerClient().unpauseContainerCmd(container.getContainerId()).exec();
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
