package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.KafkaException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Sends outbox events to Kafka without ever letting a later event of a partition key overtake an earlier one.
 *
 * <p>Log lines carry identifiers and the error type only: payloads hold IBANs and names (see also the producer
 * listener in {@link OutboxRelayConfig}).
 *
 * <p>Events are sent in waves: each wave carries the next event of every key that is still going, so different keys
 * travel in parallel, and the next event of a key leaves only after Kafka acknowledged the previous one. A key whose
 * send fails stops for this round; its remaining events stay unpublished and are retried, in order, next round.
 */
@Component
class KafkaOrderedSender {

    static final String EVENT_ID_HEADER = "eventId";
    static final String EVENT_TYPE_HEADER = "eventType";
    static final String SCHEMA_VERSION_HEADER = "schemaVersion";
    /** W3C trace context (ADR-0019); consumers continue the trace of the request that wrote the event. */
    static final String TRACEPARENT_HEADER = "traceparent";

    private static final Logger LOG = LoggerFactory.getLogger(KafkaOrderedSender.class);

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final Duration sendTimeout;

    KafkaOrderedSender(KafkaTemplate<String, String> kafkaTemplate, OutboxRelayProperties properties) {
        this.kafkaTemplate = kafkaTemplate;
        this.sendTimeout = properties.sendTimeout();
    }

    /** {@code events} in sequence order; returns the ids of the events Kafka acknowledged. */
    Set<UUID> send(List<PendingOutboxEvent> events) {
        Set<UUID> acknowledged = new HashSet<>();
        List<Deque<PendingOutboxEvent>> going = queuePerKey(events);
        while (!going.isEmpty()) {
            going = sendWave(going, acknowledged);
        }
        return acknowledged;
    }

    /** One queue per partition key, each in sequence order. */
    private static List<Deque<PendingOutboxEvent>> queuePerKey(List<PendingOutboxEvent> events) {
        return new ArrayList<>(events.stream()
                .collect(Collectors.groupingBy(PendingOutboxEvent::partitionKey, LinkedHashMap::new,
                        Collectors.toCollection(ArrayDeque::new)))
                .values());
    }

    /**
     * Sends the next event of every key still going, then waits for each; returns the keys that may continue: those
     * whose event was acknowledged and that have more to send.
     */
    private List<Deque<PendingOutboxEvent>> sendWave(List<Deque<PendingOutboxEvent>> going, Set<UUID> acknowledged) {
        List<CompletableFuture<?>> sent = going.stream().<CompletableFuture<?>>map(queue -> send(queue.peekFirst()))
                .toList();
        List<Deque<PendingOutboxEvent>> continuing = new ArrayList<>();
        for (int index = 0; index < going.size(); index++) {
            Deque<PendingOutboxEvent> queue = going.get(index);
            PendingOutboxEvent event = queue.pollFirst();
            if (isAcknowledged(event, sent.get(index))) {
                acknowledged.add(event.id());
                addIfNotEmpty(continuing, queue);
            }
        }
        return continuing;
    }

    private static void addIfNotEmpty(List<Deque<PendingOutboxEvent>> queues, Deque<PendingOutboxEvent> queue) {
        if (!queue.isEmpty()) {
            queues.add(queue);
        }
    }

    private CompletableFuture<?> send(PendingOutboxEvent event) {
        ProducerRecord<String, String> message = new ProducerRecord<>(event.topic(), event.partitionKey(),
                event.payload());
        message.headers()
                .add(EVENT_ID_HEADER, utf8(event.id().toString()))
                .add(EVENT_TYPE_HEADER, utf8(event.eventType()))
                .add(SCHEMA_VERSION_HEADER, utf8(Integer.toString(event.schemaVersion())));
        event.traceParentIfTraced()
                .ifPresent(traceParent -> message.headers().add(TRACEPARENT_HEADER, utf8(traceParent)));
        try {
            return kafkaTemplate.send(message);
        } catch (KafkaException | org.springframework.kafka.KafkaException exception) {
            return CompletableFuture.failedFuture(exception);
        }
    }

    /**
     * Not interruptible on purpose: the wait is bounded by the send timeout, and an event Kafka may already hold is
     * then simply reported as not published and sent again later (at least once).
     */
    private boolean isAcknowledged(PendingOutboxEvent event, CompletableFuture<?> sent) {
        try {
            sent.orTimeout(sendTimeout.toMillis(), TimeUnit.MILLISECONDS).join();
            return true;
        } catch (CompletionException | CancellationException exception) {
            LOG.warn("Outbox event not published, its partition key waits for the next round: eventId={} topic={} "
                            + "errorType={}", event.id(), event.topic(),
                    NestedExceptionUtils.getMostSpecificCause(exception).getClass().getSimpleName());
            return false;
        }
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
