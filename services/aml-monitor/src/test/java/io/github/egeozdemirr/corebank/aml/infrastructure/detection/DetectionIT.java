package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.DeadLetters;
import io.github.egeozdemirr.corebank.aml.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.TestMessages;
import io.github.egeozdemirr.corebank.aml.support.TopicClient;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.StreamsBuilderFactoryBean;
import org.springframework.kafka.support.KafkaHeaders;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Detection against a real broker, exactly once (ADR-0028): the application runs and reports it, invalid events reach
 * the dead-letter topic in a committed transaction, each event id is remembered once in the state store's changelog,
 * and a rule's match becomes an alert event and an alert row.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class DetectionIT {

    private static final String POSTED = EventCatalog.TRANSFER_POSTED_V1.topic();
    private static final String OPENED = EventCatalog.ACCOUNT_OPENED_V1.topic();
    private static final String ALERTS = EventCatalog.AML_ALERT_RAISED_V1.topic();
    private static final String APPLICATION_ID = "corebank.aml-monitor.detection";
    private static final String CHANGELOG = APPLICATION_ID + "-" + DetectionTopology.SEEN_EVENT_IDS + "-changelog";
    private static final Duration STARTUP = Duration.ofSeconds(60);

    @Autowired
    private KafkaContainer kafka;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private DetectionProgressJob progress;

    @Autowired
    private StreamsBuilderFactoryBean streams;

    private TopicClient topics;

    @BeforeEach
    void waitForDetection() {
        topics = new TopicClient(kafka.getBootstrapServers());
        await().atMost(STARTUP).untilAsserted(() -> assertThat(consuming().value()).isOne());
    }

    @Test
    void invalidEvent_reachesTheDeadLetterTopic() {
        UUID eventId = UUID.randomUUID();
        String accountId = UUID.randomUUID().toString();
        String wrongType = TestMessages.accountOpened(eventId, UUID.randomUUID(), TestMessages.OCCURRED_AT);

        topics.publish(POSTED, accountId, wrongType, eventId);

        ConsumerRecord<byte[], byte[]> deadLetter = topics.readUntil(KafkaContainerConfiguration.DEAD_LETTER_TOPIC,
                        received -> received.stream().anyMatch(message -> accountId.equals(TopicClient.text(
                                message.key())))).stream()
                .filter(message -> accountId.equals(TopicClient.text(message.key())))
                .findFirst().orElseThrow();
        assertThat(TopicClient.text(deadLetter.value())).isEqualTo(wrongType);
        assertThat(TopicClient.text(deadLetter.headers().lastHeader(KafkaHeaders.DLT_ORIGINAL_TOPIC).value()))
                .isEqualTo(POSTED);
        assertThat(meters.get(DeadLetters.METER).counter().count()).isPositive();
    }

    @Test
    void eventDeliveredTwice_isRememberedOnce() {
        UUID repeated = UUID.randomUUID();
        UUID next = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        String message = TestMessages.transferPosted(repeated, accountId, TestMessages.OCCURRED_AT);

        topics.publish(POSTED, accountId.toString(), message, repeated);
        topics.publish(POSTED, accountId.toString(), message, repeated);
        topics.publish(POSTED, accountId.toString(), TestMessages.transferPosted(next, accountId,
                TestMessages.OCCURRED_AT.plusSeconds(1)), next);

        // One partition, in order: once the next event is remembered, the repeated one has been processed twice.
        List<ConsumerRecord<byte[], byte[]>> remembered = topics.readUntil(CHANGELOG,
                received -> rememberedTimes(received, next) == 1);
        assertThat(rememberedTimes(remembered, repeated)).isOne();
    }

    /** From the monitored topics to the alert table: detection raises the alert, the alert store keeps it. */
    @Test
    void largeTransferFromANewAccount_isRaisedAndStored() {
        UUID accountId = UUID.randomUUID();
        UUID opening = UUID.randomUUID();
        UUID transfer = UUID.randomUUID();
        topics.publish(OPENED, accountId.toString(),
                TestMessages.accountOpened(opening, accountId, TestMessages.OCCURRED_AT), opening);
        topics.publish(POSTED, accountId.toString(), TestMessages.transfer(transfer, UUID.randomUUID(), accountId,
                UUID.randomUUID(), "60000.00", TestMessages.OCCURRED_AT.plusSeconds(60)), transfer);

        ConsumerRecord<byte[], byte[]> alert = topics.readUntil(ALERTS,
                        received -> received.stream().anyMatch(message -> isAbout(message, accountId))).stream()
                .filter(message -> isAbout(message, accountId))
                .findFirst().orElseThrow();
        assertThat(TopicClient.text(alert.value())).contains("\"ruleId\":\"R04\"", opening.toString(),
                transfer.toString());
        await().atMost(STARTUP).untilAsserted(() -> assertThat(jdbc.sql(
                        "SELECT rule_id FROM aml_alert WHERE account_id = ?").param(accountId)
                .query(String.class).list()).containsExactly("R04"));
    }

    /**
     * What waits while detection does not process is measured from outside it (alarm CorebankAmlDetectionBehind), and
     * nothing is left once it has caught up.
     */
    @Test
    void whatDetectionHasNotProcessed_isMeasured() {
        await().atMost(STARTUP).untilAsserted(() -> assertThat(waiting(POSTED) + waiting(OPENED)).isZero());
        String accountId = UUID.randomUUID().toString();

        streams.stop();
        try {
            topics.publish(OPENED, accountId, TestMessages.accountOpened(UUID.randomUUID(),
                    UUID.fromString(accountId), TestMessages.OCCURRED_AT), UUID.randomUUID());
            topics.publish(OPENED, accountId, TestMessages.accountOpened(UUID.randomUUID(),
                    UUID.fromString(accountId), TestMessages.OCCURRED_AT), UUID.randomUUID());
            await().atMost(STARTUP).untilAsserted(() -> assertThat(waiting(OPENED)).isEqualTo(2));
            assertThat(waiting(POSTED)).isZero();
        } finally {
            streams.start();
        }

        await().atMost(STARTUP).untilAsserted(() -> assertThat(waiting(OPENED)).isZero());
    }

    private long waiting(String topic) {
        progress.run();
        return sumOf(DetectionProgressJob.END_OFFSET, topic) - sumOf(DetectionProgressJob.PROCESSED_OFFSET, topic);
    }

    private long sumOf(String meter, String topic) {
        return meters.get(meter).tag("topic", topic).gauges().stream().mapToLong(gauge -> Math.round(gauge.value()))
                .sum();
    }

    private static boolean isAbout(ConsumerRecord<byte[], byte[]> message, UUID accountId) {
        return accountId.toString().equals(TopicClient.text(message.key()));
    }

    /** A window store's changelog key is the stored key followed by the window's time and a sequence number. */
    private static long rememberedTimes(List<ConsumerRecord<byte[], byte[]>> changelog, UUID eventId) {
        byte[] key = eventId.toString().getBytes(StandardCharsets.UTF_8);
        return changelog.stream()
                .filter(record -> record.key().length > key.length
                        && Arrays.equals(Arrays.copyOf(record.key(), key.length), key))
                .count();
    }

    private Gauge consuming() {
        return meters.get("corebank.consumer.consuming").tag("consumer", APPLICATION_ID).gauge();
    }
}
