package io.github.egeozdemirr.corebank.audit.infrastructure.messaging;

import io.micrometer.core.instrument.Counter;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;

/**
 * Logs an ERROR for every event that went to the dead-letter topic: such an event is missing from the audit trail
 * until an operator reprocesses it (ADR-0010). The line carries the event id, the source topic and the error type,
 * nothing else (see {@link MessageLogFields}). Each one also counts in {@code corebank.consumer.dead.lettered}, the
 * meter the dead-letter alarm watches (ADR-0018).
 */
final class DeadLetterLoggingRecoverer implements ConsumerRecordRecoverer {

    private static final Logger LOG = LoggerFactory.getLogger(DeadLetterLoggingRecoverer.class);

    private final ConsumerRecordRecoverer deadLetterPublisher;
    private final Counter deadLettered;

    DeadLetterLoggingRecoverer(ConsumerRecordRecoverer deadLetterPublisher, Counter deadLettered) {
        this.deadLetterPublisher = deadLetterPublisher;
        this.deadLettered = deadLettered;
    }

    /**
     * Publishes first: if that fails, the event is not dead-lettered but retried, and nothing is logged or counted
     * here.
     */
    @Override
    public void accept(ConsumerRecord<?, ?> message, Exception exception) {
        deadLetterPublisher.accept(message, exception);
        deadLettered.increment();
        LOG.error("Event sent to the dead-letter topic; it is missing from the audit trail until reprocessed: "
                        + "eventId={} topic={} errorType={}", MessageLogFields.eventId(message), message.topic(),
                MessageLogFields.errorType(exception));
    }
}
