package io.github.egeozdemirr.corebank.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.audit.application.RecordAuditEventService;
import io.github.egeozdemirr.corebank.audit.application.VerifyAuditChainService;
import io.github.egeozdemirr.corebank.audit.domain.verification.ChainVerification;
import io.github.egeozdemirr.corebank.audit.infrastructure.crypto.CryptoFixtures;
import io.github.egeozdemirr.corebank.audit.infrastructure.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.audit.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.audit.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.audit.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import io.github.egeozdemirr.corebank.audit.support.TestKeys;
import io.github.egeozdemirr.corebank.audit.support.TopicReader;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.testcontainers.kafka.KafkaContainer;

/** The audit consumer end to end: Kafka topics in, hash-chained rows in PostgreSQL out (ADR-0010, ADR-0011). */
// Spring Boot configures trace propagation only while export is on (ADR-0019); only the exporter is off.
@SpringBootTest(properties = "management.tracing.export.otlp.enabled=false")
@AutoConfigureTracing
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
class AuditTrailIT {

    private static final Duration RECORDING_TIMEOUT = Duration.ofSeconds(60);
    private static final String EVENT_ID_HEADER = "eventId";
    private static final String DEAD_LETTER_LINE = "Event sent to the dead-letter topic";
    private static final String DEAD_LETTERED_METER = "corebank.consumer.dead.lettered";
    /** W3C trace context as the outbox relay sends it (ADR-0019). */
    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String TRACEPARENT = "00-" + TRACE_ID + "-00f067aa0ba902b7-01";
    private static final FieldCipher CIPHER = CryptoFixtures.cipher(TestKeys.PAYLOAD_KEYS);

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private KafkaContainer kafkaContainer;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private RecordAuditEventService recordAuditEventService;

    @Autowired
    private VerifyAuditChainService verifyAuditChainService;

    /** Stored encrypted (ADR-0014), and the ciphertext decrypts, bound to its event, to the published characters. */
    @Test
    void everyCatalogTopic_isRecordedExactlyAsPublished() {
        Map<UUID, EventCatalog> published = Arrays.stream(EventCatalog.values())
                .collect(Collectors.toMap(definition -> UUID.randomUUID(), definition -> definition));

        published.forEach((eventId, definition) -> publish(definition.topic(), eventId,
                TestEvents.message(eventId, definition)));

        published.keySet().forEach(this::awaitRecorded);
        published.forEach((eventId, definition) -> {
            Map<String, Object> row = jdbcClient.sql("SELECT * FROM audit_record WHERE event_id = :eventId")
                    .param("eventId", eventId).query().singleRow();
            assertThat(row).containsEntry("topic", definition.topic())
                    .containsEntry("event_type", definition.eventType())
                    .containsEntry("actor_user_id", TestEvents.ACTOR)
                    .containsEntry("correlation_id", TestEvents.CORRELATION_ID)
                    .containsEntry("hash_format", "corebank-audit-chain/v2")
                    .containsEntry("payload", null);
            byte[] ciphertext = (byte[]) row.get("payload_ciphertext");
            assertThat(new String(ciphertext, StandardCharsets.ISO_8859_1))
                    .doesNotContain(TestEvents.PERSONAL_DATA_MARKER);
            assertThat(CIPHER.decrypt(ciphertext, ProtectedColumn.AUDIT_RECORD_PAYLOAD, eventId))
                    .isEqualTo(TestEvents.message(eventId, definition));
        });
        assertChainValid();
    }

    /** At-least-once delivery: the same event arriving twice leaves one record (ADR-0010). */
    @Test
    void redeliveredEvent_isRecordedOnce() {
        UUID eventId = UUID.randomUUID();
        UUID later = UUID.randomUUID();
        String topic = EventCatalog.TRANSFER_REQUESTED_V1.topic();
        String key = "account-" + UUID.randomUUID();

        publish(topic, key, eventId, TestEvents.message(eventId, EventCatalog.TRANSFER_REQUESTED_V1));
        publish(topic, key, eventId, TestEvents.message(eventId, EventCatalog.TRANSFER_REQUESTED_V1));
        publish(topic, key, later, TestEvents.message(later, EventCatalog.TRANSFER_REQUESTED_V1));

        // Same key, same partition: once the later event is recorded, both deliveries before it were handled.
        awaitRecorded(later);
        assertThat(recordsOf(eventId)).isEqualTo(1);
        assertChainValid();
    }

    /** Appends take turns on the chain head: no fork, no gap, however many arrive at once (ADR-0011). */
    @Test
    void concurrentAppends_keepTheChainLinear() throws Exception {
        int threads = 8;
        int eventsPerThread = 25;
        List<Callable<Void>> appenders = new ArrayList<>();
        IntStream.range(0, threads).forEach(thread -> appenders.add(() -> {
            IntStream.range(0, eventsPerThread)
                    .forEach(index -> recordAuditEventService.record(TestEvents.event(UUID.randomUUID())));
            return null;
        }));
        UUID contested = UUID.randomUUID();
        IntStream.range(0, threads).forEach(thread -> appenders.add(() -> {
            recordAuditEventService.record(TestEvents.event(contested));
            return null;
        }));

        ExecutorService executor = Executors.newFixedThreadPool(threads * 2);
        try {
            for (Future<Void> appended : executor.invokeAll(appenders)) {
                appended.get();
            }
        } finally {
            executor.shutdown();
        }

        assertThat(recordsOf(contested)).isEqualTo(1);
        Map<String, Object> numbering = jdbcClient.sql(
                "SELECT count(*) AS records, max(sequence_number) AS last FROM audit_record").query().singleRow();
        assertThat(numbering.get("records")).isEqualTo(numbering.get("last"));
        assertChainValid();
    }

    @Test
    void invalidEvent_goesToTheDeadLetterTopicWithAnErrorLogWithoutPersonalData(CapturedOutput output) {
        UUID eventId = UUID.randomUUID();
        String key = "account-" + UUID.randomUUID();
        String topic = EventCatalog.TRANSFER_POSTED_V1.topic();
        String failedOnPostedTopic = TestEvents.message(eventId, EventCatalog.TRANSFER_FAILED_V1);
        long deadLetteredBefore = deadLettered();

        publish(topic, key, eventId, failedOnPostedTopic, TRACEPARENT);

        ConsumerRecord<String, String> deadLetter = new TopicReader(kafkaContainer.getBootstrapServers())
                .readKey(KafkaContainerConfiguration.DEAD_LETTER_TOPIC, key);
        assertThat(deadLetter.value()).isEqualTo(failedOnPostedTopic);
        assertThat(TopicReader.header(deadLetter, KafkaHeaders.DLT_ORIGINAL_TOPIC)).isEqualTo(topic);
        assertThat(TopicReader.header(deadLetter, EVENT_ID_HEADER)).isEqualTo(eventId.toString());
        assertThat(recordsOf(eventId)).isZero();
        await().atMost(RECORDING_TIMEOUT).untilAsserted(() -> assertThat(output.getOut()).contains(DEAD_LETTER_LINE
                + "; it is missing from the audit trail until reprocessed: eventId=" + eventId + " topic=" + topic
                + " errorType=InvalidAuditEventException/EVENT_TYPE_MISMATCH"));
        assertThat(deadLettered()).isEqualTo(deadLetteredBefore + 1);
        // The ERROR line is a JSON object in the trace of the request that published the event.
        assertThat(output.getOut()).containsPattern("\\{\"@timestamp\":.*\"message\":\"" + DEAD_LETTER_LINE
                + "[^\"]*eventId=" + eventId + ".*\"traceId\":\"" + TRACE_ID + "\"");
        assertThat(output.getAll()).doesNotContain(TestEvents.PERSONAL_DATA_MARKER);
    }

    /** A database failure is retried until it clears; the event is neither lost nor dead-lettered (ADR-0010). */
    @Test
    void databaseFailure_isRetriedUntilTheEventIsRecorded(CapturedOutput output) {
        UUID eventId = UUID.randomUUID();
        jdbcClient.sql("ALTER TABLE audit_record RENAME TO audit_record_unavailable").update();
        try {
            publish(EventCatalog.ACCOUNT_OPENED_V1.topic(), eventId,
                    TestEvents.message(eventId, EventCatalog.ACCOUNT_OPENED_V1));
            await().atMost(RECORDING_TIMEOUT).untilAsserted(() -> assertThat(output.getOut())
                    .contains("Event could not be recorded: eventId=" + eventId, "attempt=2"));
        } finally {
            jdbcClient.sql("ALTER TABLE audit_record_unavailable RENAME TO audit_record").update();
        }

        awaitRecorded(eventId);
        assertThat(output.getAll()).doesNotContain(DEAD_LETTER_LINE).doesNotContain(TestEvents.PERSONAL_DATA_MARKER);
        assertChainValid();
    }

    private void publish(String topic, UUID eventId, String message) {
        publish(topic, "account-" + UUID.randomUUID(), eventId, message);
    }

    private void publish(String topic, String key, UUID eventId, String message) {
        kafkaTemplate.send(record(topic, key, eventId, message)).join();
    }

    private void publish(String topic, String key, UUID eventId, String message, String traceParent) {
        ProducerRecord<String, String> record = record(topic, key, eventId, message);
        record.headers().add("traceparent", traceParent.getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record).join();
    }

    private static ProducerRecord<String, String> record(String topic, String key, UUID eventId, String message) {
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, key, message);
        record.headers().add(EVENT_ID_HEADER, eventId.toString().getBytes(StandardCharsets.UTF_8));
        return record;
    }

    private void awaitRecorded(UUID eventId) {
        await().atMost(RECORDING_TIMEOUT).untilAsserted(() -> assertThat(recordsOf(eventId)).isEqualTo(1));
    }

    private long recordsOf(UUID eventId) {
        return jdbcClient.sql("SELECT count(*) FROM audit_record WHERE event_id = :eventId")
                .param("eventId", eventId).query(Long.class).single();
    }

    /** The listener may still be appending, so the count is taken before the walk: it can only grow. */
    private void assertChainValid() {
        long recordsBefore = jdbcClient.sql("SELECT count(*) FROM audit_record").query(Long.class).single();
        ChainVerification verification = verifyAuditChainService.verify();
        assertThat(verification.isValid()).as(verification.toString()).isTrue();
        assertThat(verification.verifiedRecords()).isGreaterThanOrEqualTo(recordsBefore);
    }

    /** Whole events: the counter only ever moves in steps of one. */
    private long deadLettered() {
        return (long) meters.get(DEAD_LETTERED_METER).counter().count();
    }
}
