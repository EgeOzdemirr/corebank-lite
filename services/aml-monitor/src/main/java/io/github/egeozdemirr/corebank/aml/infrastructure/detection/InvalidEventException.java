package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import java.util.Objects;

/**
 * An event that can never be monitored as it is: retrying cannot help, so it goes to the dead-letter topic
 * (ADR-0010). The message names the violated rule and at most a field name, never a value: events carry IBANs and
 * names. For the same reason a cause is kept without its message, because parsers quote the text they failed on: its
 * type and stack trace are kept, which is what locating the problem needs.
 */
final class InvalidEventException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Why the event was refused; logged as the error type of a dead-lettered event. */
    enum Violation {
        MALFORMED_JSON,
        MISSING_FIELD,
        INVALID_FIELD,
        UNKNOWN_TOPIC,
        EVENT_TYPE_MISMATCH,
        SCHEMA_VERSION_MISMATCH
    }

    private final Violation violation;

    InvalidEventException(Violation violation, String field) {
        super(describe(violation, field));
        this.violation = Objects.requireNonNull(violation, "violation");
    }

    InvalidEventException(Violation violation, String field, Throwable cause) {
        super(describe(violation, field), new RedactedCause(cause));
        this.violation = Objects.requireNonNull(violation, "violation");
    }

    Violation violation() {
        return violation;
    }

    /** The error type of the ERROR line and the dead-letter headers: the class and the violation, nothing else. */
    String errorType() {
        return InvalidEventException.class.getSimpleName() + "/" + violation;
    }

    private static String describe(Violation violation, String field) {
        return "Event cannot be monitored: " + violation + " (" + field + ")";
    }

    /** A cause reduced to its type and stack trace. */
    private static final class RedactedCause extends RuntimeException {

        private static final long serialVersionUID = 1L;

        RedactedCause(Throwable cause) {
            super(cause.getClass().getName() + " (message withheld: it may quote the event)");
            setStackTrace(cause.getStackTrace());
        }
    }
}
