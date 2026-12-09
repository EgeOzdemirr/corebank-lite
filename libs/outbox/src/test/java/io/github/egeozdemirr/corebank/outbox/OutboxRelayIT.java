package io.github.egeozdemirr.corebank.outbox;

import static io.github.egeozdemirr.corebank.outbox.TopicReader.eventIdsByKey;
import static io.github.egeozdemirr.corebank.outbox.TopicReader.header;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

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

/** The relay against real PostgreSQL and Kafka: outages, ordering, headers, failures and cleanup (ADR-0007). */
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
    private JdbcClient jdbcClient;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private KafkaContainer kafka;

    @Autowired
    private Clock clock;

    @Autowired
    private OutboxPayloadCodec codec;

    @Autowired
    private JdbcOutboxRelayStore store;

    @Autowired
    private KafkaOrderedSender sender;

    @Autowired
    private RecordingOutboxJobs jobs;

    private OutboxRows rows;
    private TopicReader reader;

    @BeforeEach
    void setUp() {
        rows = new OutboxRows(jdbcClient, codec);
        reader = new TopicReader(kafka.getBootstrapServers());
    }

    /** The message reaches its topic as written, keyed by its partition key, with the event's headers. */
    @Test
    void event_reachesItsTopicUnchangedWithItsKeyAndHeaders() {
        String key = newKey();
        UUID eventId = rows.addUnpublished(key);

        assertThat(relay.relayBacklog()).isTrue();

        ConsumerRecord<String, String> message = reader.readKeys(OutboxRows.TOPIC, Set.of(key), 1).getFirst();
        assertThat(message.value()).isEqualTo(OutboxRows.marker(eventId));
        assertThat(header(message, OutboxHeaders.EVENT_ID)).isEqualTo(eventId.toString());
        assertThat(header(message, OutboxHeaders.EVENT_TYPE)).isEqualTo(OutboxRows.EVENT_TYPE);
        assertThat(header(message, OutboxHeaders.SCHEMA_VERSION)).isEqualTo("1");
    }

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

        assertThat(header(reader.readKeys(OutboxRows.TOPIC, Set.of(key), 1).getFirst(), OutboxHeaders.TRACEPARENT))
                .isEqualTo(traceParent);
    }

    /** The backlog age is that of the oldest waiting event, and zero once the relay has published everything. */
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

    /** The runs while Kafka is down fail, although the relay itself handles the error (ADR-0018). */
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
            assertThat(relay.relayBacklog()).isFalse();
            assertThat(rows.countUnpublished(allOf(written))).isEqualTo(keys.size() * EVENTS_PER_KEY);
        } finally {
            unpause(kafka);
        }

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
            relay.relayBacklog();
            assertThat(rows.countUnpublished(allOf(written))).isZero();
        });
        assertThat(relay.relayBacklog()).isTrue();
        Map<String, List<UUID>> delivered = eventIdsByKey(
                reader.readKeys(OutboxRows.TOPIC, Set.copyOf(keys), keys.size() * EVENTS_PER_KEY));
        // At least once: a duplicate may appear if an acknowledgement was lost, but never ahead of its predecessors.
        keys.forEach(key -> assertThat(firstOccurrences(delivered.get(key)))
                .containsExactlyElementsOf(written.get(key)));
    }

    /**
     * Spring Kafka's default producer listener logs the whole message on a failed send; the library's listener keeps
     * every message's contents out of the log, since they may hold IBANs and names (KVKK).
     */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void failedSends_logNoMessageContents(CapturedOutput output) {
        String key = newKey();
        UUID eventId;
        pause(kafka);
        try {
            eventId = rows.addUnpublished(key);
            relay.relayBacklog();
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(output)
                    .contains("Exception thrown when sending a message")
                    .contains("errorType="));
        } finally {
            unpause(kafka);
        }

        assertThat(output).doesNotContain(PAYLOAD_IN_LOG).doesNotContain(OutboxRows.marker(eventId));
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
            relay.relayBacklog();
            assertThat(rows.countUnpublished(List.of(eventId))).isZero();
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
     * A row the codec cannot decode is never skipped (ADR-0010): the round fails and rolls back, the row stays
     * unpublished, and the error names the row, not its contents.
     */
    @Test
    void rowWithAnotherRowsPayload_isNeitherPublishedNorSkipped() {
        String partitionKey = newKey();
        UUID moved = rows.addUnpublishedWithPayloadOf(UUID.randomUUID(), partitionKey);
        try {
            assertThatThrownBy(relay::relayBacklog)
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

    /** Every scheduled run is reported to the service's job monitoring (ADR-0018); a disabled relay does not run. */
    @Test
    void scheduledRuns_reportTheirOutcomeToTheJobs() {
        OutboxRelayProperties enabled = new OutboxRelayProperties(true, 100, Duration.ofSeconds(6),
                Duration.ofDays(7), 1000);
        jobs.forget();

        relay.relayOnSchedule();
        cleanup.cleanUpOnSchedule();
        assertThat(jobs.runs()).isEmpty();

        new OutboxRelay(store, sender, transactionTemplate, enabled, clock, jobs).relayOnSchedule();
        new OutboxCleanup(store, enabled, clock, jobs).cleanUpOnSchedule();
        assertThat(jobs.runs()).containsExactly(OutboxRelay.JOB_NAME + " succeeded",
                OutboxCleanup.JOB_NAME + " succeeded");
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
