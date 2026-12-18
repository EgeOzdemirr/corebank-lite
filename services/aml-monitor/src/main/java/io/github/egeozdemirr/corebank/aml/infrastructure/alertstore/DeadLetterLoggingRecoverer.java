package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.DeadLetters;
import io.micrometer.core.instrument.Counter;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;

/**
 * Logs an ERROR for every event aml-monitor's plain consumers sent to the dead-letter topic: an alert is not stored,
 * and a transfer's parties are not held, until an operator reprocesses it (ADR-0010). The line carries the event id,
 * the source topic and the error type, nothing else. Each one also counts in {@code corebank.consumer.dead.lettered},
 * the meter the dead-letter alarm watches (ADR-0018).
 */
final class DeadLetterLoggingRecoverer implements ConsumerRecordRecoverer {

    private static final Logger LOG = LoggerFactory.getLogger(DeadLetterLoggingRecoverer.class);

    private final ConsumerRecordRecoverer deadLetterPublisher;
    private final Counter deadLettered;

    DeadLetterLoggingRecoverer(ConsumerRecordRecoverer deadLetterPublisher, Counter deadLettered) {
        this.deadLetterPublisher = deadLetterPublisher;
        this.deadLettered = deadLettered;
    }

    /** Publishes first: if that fails, the event is retried, and nothing is logged or counted here. */
    @Override
    public void accept(ConsumerRecord<?, ?> message, Exception exception) {
        deadLetterPublisher.accept(message, exception);
        deadLettered.increment();
        LOG.error("Event sent to the dead-letter topic; nothing of it is stored until it is reprocessed: "
                        + "eventId={} topic={} errorType={}", DeadLetters.eventId(message.headers()), message.topic(),
                DeadLetters.errorType(exception));
    }
}
