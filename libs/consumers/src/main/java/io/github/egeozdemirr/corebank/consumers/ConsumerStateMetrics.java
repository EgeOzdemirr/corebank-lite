package io.github.egeozdemirr.corebank.consumers;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.kafka.event.ConsumerRetryAuthEvent;
import org.springframework.kafka.event.ConsumerRetryAuthSuccessfulEvent;
import org.springframework.kafka.event.ConsumerStartedEvent;
import org.springframework.kafka.event.ConsumerStoppedEvent;
import org.springframework.kafka.event.KafkaEvent;
import org.springframework.kafka.listener.MessageListenerContainer;

/**
 * Whether each Kafka consumer of the service is consuming, as the gauge {@value #METER}: 1 while it runs and Kafka
 * accepts it, 0 while it waits after Kafka refused its credentials or its access, and after it stopped (ADR-0018).
 *
 * <p>The alarm {@code CorebankConsumerNotConsuming} reads it. The service's health does not: readiness would take
 * audit-service's working API out of traffic without bringing the consumer back. Consumer lag cannot show it either,
 * since a consumer that cannot connect reports no lag at all.
 *
 * <p>The state follows Spring Kafka's events, one series per consumer thread ({@value #CONSUMER_TAG}) of each
 * listener ({@value #LISTENER_TAG}). A series appears when its consumer starts, so a listener that never starts has
 * none; the service's own alarms cover a service that does not start. A Kafka Streams application reports through
 * {@link #record} instead, with its application id as both tags ({@link StreamsConsumerMonitor}).
 */
public class ConsumerStateMetrics {

    static final String METER = "corebank.consumer.consuming";
    static final String LISTENER_TAG = "listener";
    static final String CONSUMER_TAG = "consumer";

    private static final Logger LOG = LoggerFactory.getLogger(ConsumerStateMetrics.class);
    private static final int CONSUMING = 1;
    private static final int NOT_CONSUMING = 0;

    private final MeterRegistry meters;
    private final Map<String, AtomicInteger> stateByConsumer = new ConcurrentHashMap<>();

    public ConsumerStateMetrics(MeterRegistry meters) {
        this.meters = meters;
    }

    @EventListener
    public void onStarted(ConsumerStartedEvent event) {
        update(event, CONSUMING);
    }

    /** Published on every refused poll; the consumer waits for the retry interval and polls again. */
    @EventListener
    public void onRefused(ConsumerRetryAuthEvent event) {
        if (update(event, NOT_CONSUMING)) {
            LOG.warn("Kafka refused the consumer {} ({}); it keeps retrying and consumes nothing meanwhile",
                    consumerId(event), event.getReason());
        }
    }

    @EventListener
    public void onAcceptedAgain(ConsumerRetryAuthSuccessfulEvent event) {
        if (update(event, CONSUMING)) {
            LOG.info("Kafka accepts the consumer {} again; it continues from its committed offset", consumerId(event));
        }
    }

    @EventListener
    public void onStopped(ConsumerStoppedEvent event) {
        if (update(event, NOT_CONSUMING)) {
            LOG.warn("The consumer {} stopped ({})", consumerId(event), event.getReason());
        }
    }

    /**
     * Sets whether a consumer is consuming, registering its gauge on first sight.
     *
     * @return true when the state changed
     */
    boolean record(String listener, String consumer, boolean consuming) {
        int state = consuming ? CONSUMING : NOT_CONSUMING;
        AtomicInteger current = stateByConsumer.computeIfAbsent(consumer,
                newConsumer -> register(listener, newConsumer));
        return current.getAndSet(state) != state;
    }

    private boolean update(KafkaEvent event, int state) {
        return record(listenerId(event), consumerId(event), state == CONSUMING);
    }

    private AtomicInteger register(String listener, String consumer) {
        AtomicInteger state = new AtomicInteger(NOT_CONSUMING);
        Gauge.builder(METER, state, AtomicInteger::get)
                .description("1 while the Kafka consumer runs and Kafka accepts it, 0 while it retries after Kafka "
                        + "refused it or after it stopped")
                .tag(LISTENER_TAG, listener)
                .tag(CONSUMER_TAG, consumer)
                .register(meters);
        return state;
    }

    /** The consumer thread's container: for a concurrent listener, one of its children. */
    private static String consumerId(KafkaEvent event) {
        return event.getSource(MessageListenerContainer.class).getListenerId();
    }

    /** The listener's own container: the parent of a concurrent listener's children. */
    private static String listenerId(KafkaEvent event) {
        return event.getContainer(MessageListenerContainer.class).getListenerId();
    }
}
