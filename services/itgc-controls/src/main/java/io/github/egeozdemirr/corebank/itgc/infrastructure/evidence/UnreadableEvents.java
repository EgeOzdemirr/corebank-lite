package io.github.egeozdemirr.corebank.itgc.infrastructure.evidence;

import io.github.egeozdemirr.corebank.itgc.application.RecordEvidenceService;
import io.micrometer.core.instrument.Counter;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.RetryListener;

/**
 * What happens to an event that could not be stored. A log line gives its id, its place and the type of the error,
 * nothing else: messages hold names and IBANs, and exception messages can quote them (ADR-0010).
 */
class UnreadableEvents implements ConsumerRecordRecoverer, RetryListener {

    private static final Logger LOG = LoggerFactory.getLogger(UnreadableEvents.class);
    private static final String EVENT_ID_HEADER = "eventId";
    private static final String UNKNOWN = "unknown";

    private final EvidenceReaders readers;
    private final RecordEvidenceService evidence;
    private final ConsumerRecordRecoverer deadLetters;
    private final Counter deadLettered;

    UnreadableEvents(EvidenceReaders readers, RecordEvidenceService evidence, ConsumerRecordRecoverer deadLetters,
                     Counter deadLettered) {
        this.readers = readers;
        this.evidence = evidence;
        this.deadLetters = deadLetters;
        this.deadLettered = deadLettered;
    }

    /** If either step fails, the event stays where it is and is tried again; what is on record is not added twice. */
    @Override
    public void accept(ConsumerRecord<?, ?> message, Exception exception) {
        evidence.recordUnreadable(readers.positionOf(message));
        deadLetters.accept(message, exception);
        deadLettered.increment();
        LOG.error("Event sent to the dead-letter topic; no control can test it: eventId={} topic={} errorType={}",
                eventId(message), message.topic(), errorType(exception));
    }

    /** The error handler retries silently; without this line a stalled partition would leave no trace. */
    @Override
    public void failedDelivery(ConsumerRecord<?, ?> message, Exception exception, int deliveryAttempt) {
        LOG.warn("Event could not be stored: eventId={} topic={} partition={} offset={} attempt={} errorType={}",
                eventId(message), message.topic(), message.partition(), message.offset(), deliveryAttempt,
                errorType(exception));
    }

    /** The header is the producer's input: only a UUID is logged, so it cannot smuggle content into the log. */
    static String eventId(ConsumerRecord<?, ?> message) {
        Header header = message.headers().lastHeader(EVENT_ID_HEADER);
        if (header == null || header.value() == null) {
            return UNKNOWN;
        }
        try {
            return UUID.fromString(new String(header.value(), StandardCharsets.UTF_8)).toString();
        } catch (IllegalArgumentException notAnId) {
            return UNKNOWN;
        }
    }

    /** The innermost cause, since the listener container wraps what failed; an invalid event names its field. */
    static String errorType(Throwable exception) {
        Throwable cause = exception;
        while (!(cause instanceof InvalidEventException) && cause.getCause() != null) {
            cause = cause.getCause();
        }
        String type = cause.getClass().getSimpleName();
        return cause instanceof InvalidEventException invalid ? type + "/" + invalid.field() : type;
    }
}
