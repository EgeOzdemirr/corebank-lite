package io.github.egeozdemirr.corebank.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.notification.application.NotificationPolicy;
import io.github.egeozdemirr.corebank.notification.domain.notification.Channel;
import io.github.egeozdemirr.corebank.notification.domain.notification.NotificationTemplate;
import io.github.egeozdemirr.corebank.notification.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.notification.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.notification.support.TestEvents;
import io.github.egeozdemirr.corebank.notification.support.TopicReader;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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

/** The notification consumer end to end: transfer outcome topics in, notification rows in PostgreSQL out. */
// Spring Boot configures trace propagation only while export is on (ADR-0019); only the exporter is off.
@SpringBootTest(properties = "management.tracing.export.otlp.enabled=false")
@AutoConfigureTracing
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
class NotificationIT {

    private static final Duration PROCESSING_TIMEOUT = Duration.ofSeconds(60);
    private static final String EVENT_ID_HEADER = "eventId";
    private static final String DEAD_LETTER_LINE = "Event sent to the dead-letter topic";
    private static final String DEAD_LETTERED_METER = "corebank.consumer.dead.lettered";
    /** W3C trace context as the outbox relay sends it (ADR-0019). */
    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String TRACEPARENT = "00-" + TRACE_ID + "-00f067aa0ba902b7-01";
    private static final String POSTED_TOPIC = EventCatalog.TRANSFER_POSTED_V1.topic();
    private static final String FAILED_TOPIC = EventCatalog.TRANSFER_FAILED_V1.topic();
    private static final String REVERSED_TOPIC = EventCatalog.TRANSFER_REVERSED_V1.topic();

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private KafkaContainer kafkaContainer;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private NotificationPolicy notificationPolicy;

    private final UUID source = UUID.randomUUID();
    private final UUID target = UUID.randomUUID();

    @Test
    void channels_comeFromConfiguration() {
        assertThat(notificationPolicy.channelsFor(NotificationTemplate.TRANSFER_SENT))
                .containsExactlyInAnyOrder(Channel.EMAIL, Channel.SMS);
        assertThat(notificationPolicy.channelsFor(NotificationTemplate.TRANSFER_RECEIVED))
                .containsExactly(Channel.EMAIL);
        assertThat(notificationPolicy.channelsFor(NotificationTemplate.TRANSFER_FAILED))
                .containsExactly(Channel.EMAIL);
        assertThat(notificationPolicy.channelsFor(NotificationTemplate.TRANSFER_REVERSAL_CREDITED))
                .containsExactly(Channel.EMAIL);
        assertThat(notificationPolicy.channelsFor(NotificationTemplate.TRANSFER_REVERSAL_DEBITED))
                .containsExactlyInAnyOrder(Channel.EMAIL, Channel.SMS);
    }

    @Test
    void postedTransfer_notifiesBothHoldersWithoutLoggingPersonalData(CapturedOutput output) {
        UUID eventId = UUID.randomUUID();

        publish(POSTED_TOPIC, eventId, TestEvents.message(EventCatalog.TRANSFER_POSTED_V1, eventId, source, target));

        awaitNotifications(eventId, 3);
        assertThat(notificationsOf(eventId))
                .extracting(row -> row.get("template"), row -> row.get("channel"),
                        row -> row.get("recipient_role"), row -> row.get("recipient_account_id"))
                .containsExactlyInAnyOrder(
                        tuple("TRANSFER_SENT", "EMAIL", "SENDER", source),
                        tuple("TRANSFER_SENT", "SMS", "SENDER", source),
                        tuple("TRANSFER_RECEIVED", "EMAIL", "BENEFICIARY", target));
        assertThat(output.getOut()).contains("Notification sent (simulated)");
        assertNoPersonalData(output);
        // JSON lines (ADR-0019) without the event's actor as a field.
        assertThat(output.getAll()).contains("\"ecs\"").doesNotContain("\"actorUserId\"");
    }

    @Test
    void failedTransfer_notifiesOnlyTheSender() {
        UUID eventId = UUID.randomUUID();

        publish(FAILED_TOPIC, eventId, TestEvents.message(EventCatalog.TRANSFER_FAILED_V1, eventId, source, target));

        awaitNotifications(eventId, 1);
        assertThat(notificationsOf(eventId)).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("template", "TRANSFER_FAILED").containsEntry("channel", "EMAIL")
                    .containsEntry("recipient_account_id", source);
        });
    }

    /** A reversal is stored and logged like any outcome, with nothing of its reason or its staff (ADR-0016). */
    @Test
    void reversedTransfer_notifiesBothHoldersWithoutItsReasonOrStaff(CapturedOutput output) {
        UUID eventId = UUID.randomUUID();

        publish(REVERSED_TOPIC, eventId,
                TestEvents.message(EventCatalog.TRANSFER_REVERSED_V1, eventId, source, target));

        awaitNotifications(eventId, 3);
        assertThat(notificationsOf(eventId))
                .extracting(row -> row.get("template"), row -> row.get("channel"),
                        row -> row.get("recipient_role"), row -> row.get("recipient_account_id"))
                .containsExactlyInAnyOrder(
                        tuple("TRANSFER_REVERSAL_CREDITED", "EMAIL", "SENDER", source),
                        tuple("TRANSFER_REVERSAL_DEBITED", "EMAIL", "BENEFICIARY", target),
                        tuple("TRANSFER_REVERSAL_DEBITED", "SMS", "BENEFICIARY", target));
        assertThat(notificationsOf(eventId).toString()).doesNotContain(TestEvents.REVERSAL_INTERNALS);
        assertThat(output.getAll()).doesNotContain(TestEvents.REVERSAL_INTERNALS);
        assertNoPersonalData(output);
    }

    /** At-least-once delivery: the same event arriving twice notifies once (ADR-0010). */
    @Test
    void redeliveredEvent_notifiesOnce() {
        UUID eventId = UUID.randomUUID();
        UUID later = UUID.randomUUID();
        String message = TestEvents.message(EventCatalog.TRANSFER_POSTED_V1, eventId, source, target);

        publish(POSTED_TOPIC, eventId, message);
        publish(POSTED_TOPIC, eventId, message);
        publish(POSTED_TOPIC, later, TestEvents.message(EventCatalog.TRANSFER_POSTED_V1, later, source, target));

        // Same key, same partition: once the later event is handled, both deliveries before it were handled.
        awaitNotifications(later, 3);
        assertThat(notificationsOf(eventId)).hasSize(3);
    }

    @Test
    void invalidEvent_goesToTheDeadLetterTopicWithAnErrorLogWithoutPersonalData(CapturedOutput output) {
        UUID eventId = UUID.randomUUID();
        String failedOnPostedTopic = TestEvents.message(EventCatalog.TRANSFER_FAILED_V1, eventId, source, target);
        long deadLetteredBefore = deadLettered();

        publish(POSTED_TOPIC, eventId, failedOnPostedTopic, TRACEPARENT);

        ConsumerRecord<String, String> deadLetter = new TopicReader(kafkaContainer.getBootstrapServers())
                .readKey(KafkaContainerConfiguration.DEAD_LETTER_TOPIC, source.toString());
        assertThat(deadLetter.value()).isEqualTo(failedOnPostedTopic);
        assertThat(TopicReader.header(deadLetter, KafkaHeaders.DLT_ORIGINAL_TOPIC)).isEqualTo(POSTED_TOPIC);
        assertThat(TopicReader.header(deadLetter, EVENT_ID_HEADER)).isEqualTo(eventId.toString());
        assertThat(notificationsOf(eventId)).isEmpty();
        await().atMost(PROCESSING_TIMEOUT).untilAsserted(() -> assertThat(output.getOut()).contains(DEAD_LETTER_LINE
                + "; its holders are not notified until it is reprocessed: eventId=" + eventId + " topic="
                + POSTED_TOPIC + " errorType=InvalidTransferOutcomeException/EVENT_TYPE_MISMATCH"));
        assertThat(deadLettered()).isEqualTo(deadLetteredBefore + 1);
        // The ERROR line is a JSON object in the trace of the request that published the event.
        assertThat(output.getOut()).containsPattern("\\{\"@timestamp\":.*\"message\":\"" + DEAD_LETTER_LINE
                + "[^\"]*eventId=" + eventId + ".*\"traceId\":\"" + TRACE_ID + "\"");
        assertNoPersonalData(output);
    }

    /** A database failure is retried until it clears; the event is neither lost nor dead-lettered (ADR-0010). */
    @Test
    void databaseFailure_isRetriedUntilTheHoldersAreNotified(CapturedOutput output) {
        UUID eventId = UUID.randomUUID();
        jdbcClient.sql("ALTER TABLE notification RENAME TO notification_unavailable").update();
        try {
            publish(FAILED_TOPIC, eventId,
                    TestEvents.message(EventCatalog.TRANSFER_FAILED_V1, eventId, source, target));
            await().atMost(PROCESSING_TIMEOUT).untilAsserted(() -> assertThat(output.getOut())
                    .contains("Transfer outcome could not be notified: eventId=" + eventId, "attempt=2"));
        } finally {
            jdbcClient.sql("ALTER TABLE notification_unavailable RENAME TO notification").update();
        }

        awaitNotifications(eventId, 1);
        assertThat(output.getAll()).doesNotContain(DEAD_LETTER_LINE);
        assertNoPersonalData(output);
    }

    /** The partition key is the source account id, as the transfer-service relay publishes it. */
    private void publish(String topic, UUID eventId, String message) {
        kafkaTemplate.send(record(topic, eventId, message)).join();
    }

    private void publish(String topic, UUID eventId, String message, String traceParent) {
        ProducerRecord<String, String> record = record(topic, eventId, message);
        record.headers().add("traceparent", traceParent.getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record).join();
    }

    private ProducerRecord<String, String> record(String topic, UUID eventId, String message) {
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, source.toString(), message);
        record.headers().add(EVENT_ID_HEADER, eventId.toString().getBytes(StandardCharsets.UTF_8));
        return record;
    }

    private void awaitNotifications(UUID eventId, int expected) {
        await().atMost(PROCESSING_TIMEOUT).untilAsserted(() -> assertThat(notificationsOf(eventId))
                .hasSize(expected));
    }

    private List<Map<String, Object>> notificationsOf(UUID eventId) {
        return jdbcClient.sql("SELECT * FROM notification WHERE event_id = :eventId")
                .param("eventId", eventId).query().listOfRows();
    }

    private static void assertNoPersonalData(CapturedOutput output) {
        TestEvents.PERSONAL_DATA.forEach(personalData -> assertThat(output.getAll()).doesNotContain(personalData));
    }

    /** Whole events: the counter only ever moves in steps of one. */
    private long deadLettered() {
        return (long) meters.get(DEAD_LETTERED_METER).counter().count();
    }
}
