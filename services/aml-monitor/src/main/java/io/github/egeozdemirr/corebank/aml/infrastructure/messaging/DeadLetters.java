package io.github.egeozdemirr.corebank.aml.infrastructure.messaging;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;
import org.jspecify.annotations.Nullable;

/**
 * What detection and the alert store share about refused and failed messages (ADR-0010, ADR-0018): the one counter of
 * dead letters and the only facts a log line may give about a message, its event id and the type of the error.
 * Messages can hold names and IBANs, and exception messages can quote them, so neither is ever logged.
 */
public final class DeadLetters {

    public static final String METER = "corebank.consumer.dead.lettered";
    public static final String EVENT_ID_HEADER = "eventId";
    public static final String UNKNOWN = "unknown";

    private DeadLetters() {
    }

    /**
     * The service's one counter of dead letters, registered at zero on startup: Prometheus's {@code increase} cannot
     * see an increase in a series' first sample. The topic is in the ERROR line instead.
     */
    public static Counter counter(MeterRegistry meters) {
        return Counter.builder(METER)
                .description("Events sent to the dead-letter topic because they can never be processed")
                .register(meters);
    }

    /**
     * The event id from the header the producers set. The header is producer input: it is logged only if it is a UUID,
     * so a malformed header cannot smuggle message content into the log.
     */
    public static String eventId(Headers headers) {
        Header header = headers.lastHeader(EVENT_ID_HEADER);
        if (header == null || header.value() == null) {
            return UNKNOWN;
        }
        try {
            return UUID.fromString(new String(header.value(), StandardCharsets.UTF_8)).toString();
        } catch (IllegalArgumentException notAnId) {
            return UNKNOWN;
        }
    }

    /**
     * The class of the innermost cause, without its message: a listener container wraps what failed. An invalid event
     * names its violation instead; its own cause is a redacted copy of the parser's error.
     */
    public static String errorType(@Nullable Throwable exception) {
        if (exception == null) {
            return UNKNOWN;
        }
        Throwable cause = exception;
        while (!(cause instanceof InvalidEventException) && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause instanceof InvalidEventException invalid ? invalid.errorType() : cause.getClass().getSimpleName();
    }
}
