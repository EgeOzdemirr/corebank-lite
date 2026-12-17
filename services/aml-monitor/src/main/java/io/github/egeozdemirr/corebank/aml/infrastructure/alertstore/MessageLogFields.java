package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.jspecify.annotations.Nullable;

/**
 * The only facts about a failed message that may be logged: its event id and the type of the error. Exception
 * messages can quote a message, so neither the message nor an exception message is ever logged (ADR-0010).
 */
final class MessageLogFields {

    static final String EVENT_ID_HEADER = "eventId";
    static final String UNKNOWN = "unknown";

    private MessageLogFields() {
    }

    /**
     * The event id from the message header. The header is producer input: it is logged only if it is a UUID, so a
     * malformed header cannot smuggle message content into the log.
     */
    static String eventId(ConsumerRecord<?, ?> message) {
        Header header = message.headers().lastHeader(EVENT_ID_HEADER);
        if (header == null || header.value() == null) {
            return UNKNOWN;
        }
        try {
            return UUID.fromString(new String(header.value(), StandardCharsets.UTF_8)).toString();
        } catch (IllegalArgumentException exception) {
            return UNKNOWN;
        }
    }

    /** The class of the innermost cause: the container wraps the listener's exception. */
    static String errorType(@Nullable Throwable exception) {
        if (exception == null) {
            return UNKNOWN;
        }
        Throwable cause = exception;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getClass().getSimpleName();
    }
}
