package io.github.egeozdemirr.corebank.notification.infrastructure.messaging;

import io.github.egeozdemirr.corebank.notification.domain.transfer.InvalidTransferOutcomeException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.jspecify.annotations.Nullable;

/**
 * The only facts about a failed message that may be logged: its event id and the type of the error. Messages hold
 * IBANs and names, and exception messages can quote them, so neither is ever logged (KVKK).
 */
final class MessageLogFields {

    static final String EVENT_ID_HEADER = "eventId";
    static final String UNKNOWN = "unknown";

    private MessageLogFields() {
    }

    /**
     * The event id from the message header, set by the outbox relays. The header is producer input: it is logged only
     * if it is a UUID, so a malformed header cannot smuggle message content into the log.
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

    /** The violation of an invalid event, otherwise the class of the innermost cause (the container wraps it). */
    static String errorType(@Nullable Throwable exception) {
        if (exception == null) {
            return UNKNOWN;
        }
        Throwable cause = exception;
        while (true) {
            if (cause instanceof InvalidTransferOutcomeException invalid) {
                return InvalidTransferOutcomeException.class.getSimpleName() + "/" + invalid.violation();
            }
            if (cause.getCause() == null) {
                return cause.getClass().getSimpleName();
            }
            cause = cause.getCause();
        }
    }
}
