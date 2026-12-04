package io.github.egeozdemirr.corebank.notification.domain.transfer;

import java.util.Objects;

/**
 * A transfer outcome event that can never be processed as it is: retrying cannot help, so the consumer sends it to its
 * dead-letter topic (ADR-0010). The message names the violated rule and, at most, a field name; never a field value,
 * because events carry IBANs and names.
 *
 * <p>For the same reason a cause is kept without its message: parsers quote the text they failed on, and exceptions
 * end up in logs. Its type and stack trace are kept, which is what locating the problem needs.
 */
public final class InvalidTransferOutcomeException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Why the event was refused; logged as the error type of a dead-lettered event. */
    public enum Violation {
        MALFORMED_JSON,
        MISSING_FIELD,
        INVALID_FIELD,
        UNKNOWN_TOPIC,
        EVENT_TYPE_MISMATCH,
        SCHEMA_VERSION_MISMATCH
    }

    private final Violation violation;

    public InvalidTransferOutcomeException(Violation violation, String field) {
        super(describe(violation, field));
        this.violation = Objects.requireNonNull(violation, "violation");
    }

    public InvalidTransferOutcomeException(Violation violation, String field, Throwable cause) {
        super(describe(violation, field), new RedactedCause(cause));
        this.violation = Objects.requireNonNull(violation, "violation");
    }

    public Violation violation() {
        return violation;
    }

    private static String describe(Violation violation, String field) {
        return "Transfer outcome cannot be processed: " + violation + " (" + field + ")";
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
