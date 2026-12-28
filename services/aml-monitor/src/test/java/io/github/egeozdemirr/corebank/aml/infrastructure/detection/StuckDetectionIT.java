package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.aml.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.TestMessages;
import io.github.egeozdemirr.corebank.aml.support.TopicClient;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Detection fails on one event for good, here one stamped hours ahead of the broker's clock, which Kafka refuses on
 * detection's internal topics (ADR-0028). Every replaced thread runs again for a moment, so the gauge of
 * CorebankConsumerNotConsuming keeps returning to 1; the measured progress still shows the event as waiting. The
 * context is thrown away, as its detection never recovers.
 */
@SpringBootTest(properties = {"corebank.consumers.auth-retry-interval=1s",
    // A new thread waits until the group has given up the failed one; the default is 45 seconds.
    "spring.kafka.streams.properties.consumer.session.timeout.ms=6000",
    "spring.kafka.streams.properties.consumer.heartbeat.interval.ms=1000"})
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
@DirtiesContext
class StuckDetectionIT {

    private static final String POSTED = EventCatalog.TRANSFER_POSTED_V1.topic();
    private static final Duration AHEAD = Duration.ofHours(3);
    private static final Duration WAIT = Duration.ofSeconds(60);

    @Autowired
    private KafkaContainer kafka;
    @Autowired
    private MeterRegistry meters;
    @Autowired
    private DetectionProgressJob progress;

    @Test
    void anEventDetectionFailsOnAgainAndAgain_isStillWaiting() {
        TopicClient topics = new TopicClient(kafka.getBootstrapServers());
        await().dontCatchUncaughtExceptions().atMost(WAIT).until(this::isConsuming);
        UUID eventId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();

        topics.publish(POSTED, accountId.toString(), TestMessages.transferPosted(eventId, accountId,
                Instant.now().plus(AHEAD)), eventId);

        // The failed thread's exception is what this test is about, so Awaitility must not end it with that.
        await().dontCatchUncaughtExceptions().atMost(WAIT).until(() -> !isConsuming());
        await().dontCatchUncaughtExceptions().atMost(WAIT).until(this::isConsuming);
        progress.run();
        assertThat(sumOf(DetectionProgressJob.END_OFFSET) - sumOf(DetectionProgressJob.PROCESSED_OFFSET)).isOne();
    }

    private boolean isConsuming() {
        return meters.get("corebank.consumer.consuming").tag("consumer", "corebank.aml-monitor.detection").gauge()
                .value() > 0;
    }

    private long sumOf(String meter) {
        return meters.get(meter).tag("topic", POSTED).gauges().stream()
                .mapToLong(gauge -> Math.round(gauge.value())).sum();
    }
}
