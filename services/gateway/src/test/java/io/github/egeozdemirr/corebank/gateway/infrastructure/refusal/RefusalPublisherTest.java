package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What becomes of a refused request while Kafka takes it, does not take it, or the gateway stops (ADR-0036). */
class RefusalPublisherTest {

    private static final Instant NOON = Instant.parse("2026-12-27T12:00:00Z");
    private static final String AUDIT = "/audit/**";
    private static final int CAPACITY = 3;
    private static final Duration NEVER_IN_THIS_TEST = Duration.ofHours(1);
    private static final Duration AT_ONCE = Duration.ofMillis(1);

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final RefusalMetrics metrics = new RefusalMetrics(meters);
    private final RefusalRecorder recorder = new RefusalRecorder(CAPACITY, metrics);
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final FakeKafka kafka = new FakeKafka();
    private RefusalPublisher publisher;

    @AfterEach
    void stop() {
        if (publisher != null && publisher.isRunning()) {
            publisher.stop();
        }
    }

    @Test
    void aRequestWithAKnownUser_isAnEventOfItsOwn() {
        start(NEVER_IN_THIS_TEST);

        recorder.record(refused("auditor-1"));

        await().untilAsserted(() -> assertThat(kafka.received).hasSize(1));
        JsonNode event = jsonMapper.readTree(kafka.received.getFirst().value());
        assertThat(kafka.received.getFirst().key()).isEqualTo("auditor-1");
        assertThat(event.get("actorUserId").asString()).isEqualTo("auditor-1");
        assertThat(event.get("correlationId").asString()).isEqualTo("correlation-1");
        assertThat(event.at("/payload/kind").asString()).isEqualTo("REQUEST");
        assertThat(event.at("/payload/method").asString()).isEqualTo("GET");
    }

    @Test
    void requestsWithoutAKnownUser_areOneEventWithTheirCount() {
        IntStream.range(0, 40).forEach(request -> recorder.record(refused(null)));

        start(AT_ONCE);

        await().untilAsserted(() -> assertThat(kafka.received).hasSize(1));
        JsonNode event = jsonMapper.readTree(kafka.received.getFirst().value());
        assertThat(event.get("actorUserId").asString()).isEqualTo("system:refusal-summary");
        assertThat(event.at("/payload/kind").asString()).isEqualTo("SUMMARY");
        assertThat(event.at("/payload/count").asInt()).isEqualTo(40);
        assertThat(event.at("/payload/method").isNull()).isTrue();
    }

    /** The audit trail recognises a message it already has by its event id, so a repeated one must be the same. */
    @Test
    void whatKafkaDoesNotTake_isSentAgainUnchanged() {
        kafka.away = true;
        start(NEVER_IN_THIS_TEST);
        recorder.record(refused("auditor-1"));
        await().untilAsserted(() -> assertThat(kafka.refused).hasSizeGreaterThan(1));

        kafka.away = false;

        await().untilAsserted(() -> assertThat(kafka.received).hasSize(1));
        assertThat(kafka.refused).containsOnly(kafka.received.getFirst());
        assertThat(count(RefusalMetrics.FAILED_SENDS_METER)).isPositive();
        assertThat(count(RefusalMetrics.LOST_METER)).isZero();
    }

    @Test
    void whatDoesNotFitWhileKafkaIsAway_isLostAndCounted() {
        IntStream.range(0, CAPACITY + 2).forEach(request -> recorder.record(refused("auditor-1")));

        assertThat(count(RefusalMetrics.LOST_METER)).isEqualTo(2);
    }

    @Test
    void aStoppingGateway_sendsWhatWaits() {
        start(NEVER_IN_THIS_TEST);
        recorder.record(refused(null));
        recorder.record(refused("auditor-1"));

        publisher.stop();

        assertThat(kafka.received).hasSize(2);
        assertThat(publisher.isRunning()).isFalse();
    }

    @Test
    void aStoppingGateway_givesUpOnAnAbsentKafka_andCountsEveryRequest() {
        kafka.away = true;
        IntStream.range(0, 5).forEach(request -> recorder.record(refused(null)));
        recorder.record(refused("auditor-1"));
        start(NEVER_IN_THIS_TEST);

        publisher.stop();

        assertThat(kafka.received).isEmpty();
        assertThat(count(RefusalMetrics.LOST_METER)).isEqualTo(6);
    }

    @Test
    void theAlarmsSeriesExistFromTheStart() {
        assertThat(meters.get(RefusalMetrics.REFUSED_METER).tag("path", AUDIT).tag("status", "401")
                .tag("token", "none").counter().count()).isZero();
        recorder.record(refused(null));
        assertThat(meters.get(RefusalMetrics.REFUSED_METER).tag("path", AUDIT).tag("status", "403")
                .tag("token", "none").counter().count()).isOne();
    }

    private void start(Duration summaryInterval) {
        publisher = new RefusalPublisher(recorder, new RefusalMessages(jsonMapper), kafka, metrics,
                new RefusalProperties(CAPACITY, summaryInterval, Duration.ofMillis(10), Duration.ofSeconds(5)));
        publisher.start();
    }

    private long count(String meter) {
        return (long) meters.get(meter).counter().count();
    }

    private static RefusedRequest refused(String user) {
        return new RefusedRequest(user, "GET", AUDIT, 403, "correlation-1", NOON);
    }

    private static final class FakeKafka implements RefusalSender {

        private final List<RefusalMessage> received = new CopyOnWriteArrayList<>();
        private final List<RefusalMessage> refused = new CopyOnWriteArrayList<>();
        private volatile boolean away;

        @Override
        public List<RefusalMessage> send(List<RefusalMessage> messages) {
            if (away) {
                refused.addAll(messages);
                return new ArrayList<>(messages);
            }
            received.addAll(messages);
            return List.of();
        }
    }
}
