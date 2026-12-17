package io.github.egeozdemirr.corebank.consumers;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.apache.kafka.common.errors.GroupAuthorizationException;
import org.apache.kafka.common.errors.SaslAuthenticationException;
import org.apache.kafka.streams.KafkaStreams.State;
import org.apache.kafka.streams.errors.StreamsException;
import org.apache.kafka.streams.errors.StreamsUncaughtExceptionHandler.StreamThreadExceptionResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class StreamsConsumerMonitorTest {

    private static final String APPLICATION_ID = "corebank.example.detection";
    private static final Duration RETRY_INTERVAL = Duration.ofSeconds(10);
    private static final String RECORD_CONTENT = "TR330006100519786457841326 Ayşe Yılmaz";

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final ConsumerStateMetrics metrics = new ConsumerStateMetrics(meters);
    private final List<Duration> pauses = new ArrayList<>();
    private final StreamsConsumerMonitor monitor = new StreamsConsumerMonitor(APPLICATION_ID, metrics, RETRY_INTERVAL,
            pauses::add);

    @AfterEach
    void clearInterruptFlag() {
        Thread.interrupted();
    }

    @Test
    void newApplication_isNotConsumingYet_underItsApplicationId() {
        assertThat(gauge().value()).isZero();
        assertThat(gauge().getId().getTag(ConsumerStateMetrics.LISTENER_TAG)).isEqualTo(APPLICATION_ID);
        assertThat(gauge().getId().getTag(ConsumerStateMetrics.CONSUMER_TAG)).isEqualTo(APPLICATION_ID);
    }

    @Test
    void runningApplication_isConsuming() {
        monitor.onChange(State.REBALANCING, State.CREATED);
        assertThat(gauge().value()).isZero();

        monitor.onChange(State.RUNNING, State.REBALANCING);
        assertThat(gauge().value()).isEqualTo(1.0);
    }

    @Test
    void stoppedOrFailedApplication_isNotConsuming() {
        monitor.onChange(State.RUNNING, State.REBALANCING);

        monitor.onChange(State.PENDING_ERROR, State.RUNNING);
        assertThat(gauge().value()).isZero();

        monitor.onChange(State.RUNNING, State.REBALANCING);
        monitor.onChange(State.PENDING_SHUTDOWN, State.RUNNING);
        assertThat(gauge().value()).isZero();
    }

    @Test
    void threadRefusedByKafka_isReplacedAfterTheRetryInterval_andTheApplicationIsNotConsumingMeanwhile() {
        monitor.onChange(State.RUNNING, State.REBALANCING);

        StreamThreadExceptionResponse response = monitor.handle(
                new StreamsException(new SaslAuthenticationException("Authentication failed")));

        assertThat(response).isEqualTo(StreamThreadExceptionResponse.REPLACE_THREAD);
        assertThat(pauses).containsExactly(RETRY_INTERVAL);
        assertThat(gauge().value()).isZero();
    }

    @Test
    void replacedThreadThatKafkaAccepts_bringsTheApplicationBackToConsuming() {
        monitor.onChange(State.RUNNING, State.REBALANCING);
        monitor.handle(new StreamsException(new GroupAuthorizationException("corebank.example.detection")));

        monitor.onChange(State.REBALANCING, State.RUNNING);
        monitor.onChange(State.RUNNING, State.REBALANCING);

        assertThat(gauge().value()).isEqualTo(1.0);
    }

    @Test
    void threadThatFailsForAnyOtherReason_isReplaced_neverShutsTheApplicationDown() {
        // ADR-0010: everything but an invalid event is retried without limit; invalid ones never reach this handler.
        StreamThreadExceptionResponse response = monitor.handle(new IllegalStateException("bug"));

        assertThat(response).isEqualTo(StreamThreadExceptionResponse.REPLACE_THREAD);
        assertThat(pauses).containsExactly(RETRY_INTERVAL);
    }

    @Test
    void interruptedWait_stillAnswersReplace_andKeepsTheInterruptFlag() {
        StreamsConsumerMonitor interrupted = new StreamsConsumerMonitor(APPLICATION_ID, metrics, RETRY_INTERVAL,
                duration -> {
                    throw new InterruptedException();
                });

        StreamThreadExceptionResponse response = interrupted.handle(new IllegalStateException("bug"));

        assertThat(response).isEqualTo(StreamThreadExceptionResponse.REPLACE_THREAD);
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
    }

    @Test
    void causeTypes_nameTheClassesOnly_neverAMessage() {
        String types = StreamsConsumerMonitor.causeTypes(
                new StreamsException(new IllegalArgumentException(RECORD_CONTENT)));

        assertThat(types).isEqualTo("StreamsException <- IllegalArgumentException").doesNotContain("TR33", "Ayşe");
    }

    @Test
    void causeTypes_endOnACauseLoop() {
        IllegalStateException outer = new IllegalStateException();
        IllegalArgumentException inner = new IllegalArgumentException(outer);
        outer.initCause(inner);

        assertThat(StreamsConsumerMonitor.causeTypes(outer))
                .isEqualTo("IllegalStateException <- IllegalArgumentException");
    }

    private Gauge gauge() {
        return meters.get(ConsumerStateMetrics.METER).tag(ConsumerStateMetrics.CONSUMER_TAG, APPLICATION_ID).gauge();
    }
}
