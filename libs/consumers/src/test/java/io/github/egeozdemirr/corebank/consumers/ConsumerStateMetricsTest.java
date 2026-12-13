package io.github.egeozdemirr.corebank.consumers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.event.ConsumerRetryAuthEvent;
import org.springframework.kafka.event.ConsumerRetryAuthSuccessfulEvent;
import org.springframework.kafka.event.ConsumerStartedEvent;
import org.springframework.kafka.event.ConsumerStoppedEvent;
import org.springframework.kafka.listener.MessageListenerContainer;

class ConsumerStateMetricsTest {

    private static final String LISTENER = "audit-trail";
    private static final String CONSUMER = "audit-trail-0";
    private static final String OTHER_CONSUMER = "audit-trail-1";

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final ConsumerStateMetrics metrics = new ConsumerStateMetrics(meters);
    private final MessageListenerContainer listener = container(LISTENER);
    private final MessageListenerContainer consumer = container(CONSUMER);

    @Test
    void startedConsumer_isConsumingUnderItsListenersName() {
        metrics.onStarted(new ConsumerStartedEvent(consumer, listener));

        assertThat(gauge(CONSUMER).value()).isEqualTo(1.0);
        assertThat(meters.get(ConsumerStateMetrics.METER).gauge().getId().getTag(ConsumerStateMetrics.LISTENER_TAG))
                .isEqualTo(LISTENER);
    }

    @Test
    void refusedConsumer_isNotConsumingUntilKafkaAcceptsItAgain() {
        metrics.onStarted(new ConsumerStartedEvent(consumer, listener));

        metrics.onRefused(new ConsumerRetryAuthEvent(consumer, listener,
                ConsumerRetryAuthEvent.Reason.AUTHENTICATION));
        metrics.onRefused(new ConsumerRetryAuthEvent(consumer, listener,
                ConsumerRetryAuthEvent.Reason.AUTHENTICATION));
        assertThat(gauge(CONSUMER).value()).isZero();

        metrics.onAcceptedAgain(new ConsumerRetryAuthSuccessfulEvent(consumer, listener));
        assertThat(gauge(CONSUMER).value()).isEqualTo(1.0);
    }

    @Test
    void consumerRefusedFromItsStart_isNotConsuming() {
        // A consumer that starts while Kafka does not know its user yet, as after a recreated broker.
        metrics.onStarted(new ConsumerStartedEvent(consumer, listener));
        metrics.onRefused(new ConsumerRetryAuthEvent(consumer, listener,
                ConsumerRetryAuthEvent.Reason.AUTHORIZATION));

        assertThat(gauge(CONSUMER).value()).isZero();
    }

    @Test
    void stoppedConsumer_isNotConsuming() {
        metrics.onStarted(new ConsumerStartedEvent(consumer, listener));

        metrics.onStopped(new ConsumerStoppedEvent(consumer, listener, ConsumerStoppedEvent.Reason.ERROR));

        assertThat(gauge(CONSUMER).value()).isZero();
    }

    @Test
    void eachConsumerOfAListener_hasItsOwnSeries() {
        MessageListenerContainer otherConsumer = container(OTHER_CONSUMER);
        metrics.onStarted(new ConsumerStartedEvent(consumer, listener));
        metrics.onStarted(new ConsumerStartedEvent(otherConsumer, listener));

        metrics.onStopped(new ConsumerStoppedEvent(otherConsumer, listener, ConsumerStoppedEvent.Reason.AUTH));

        assertThat(gauge(CONSUMER).value()).isEqualTo(1.0);
        assertThat(gauge(OTHER_CONSUMER).value()).isZero();
    }

    private Gauge gauge(String consumerId) {
        return meters.get(ConsumerStateMetrics.METER).tag(ConsumerStateMetrics.CONSUMER_TAG, consumerId).gauge();
    }

    private static MessageListenerContainer container(String listenerId) {
        MessageListenerContainer container = mock(MessageListenerContainer.class);
        when(container.getListenerId()).thenReturn(listenerId);
        return container;
    }
}
