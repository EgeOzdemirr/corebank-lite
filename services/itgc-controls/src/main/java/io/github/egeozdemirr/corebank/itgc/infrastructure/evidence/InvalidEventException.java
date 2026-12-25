package io.github.egeozdemirr.corebank.itgc.infrastructure.evidence;

import org.jspecify.annotations.Nullable;

/** An event is not what its topic's contract says. It names the field at fault, never its value. */
final class InvalidEventException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String field;

    InvalidEventException(String field) {
        this(field, null);
    }

    /** The cause can quote the event: it is never logged. */
    InvalidEventException(String field, @Nullable Throwable cause) {
        super("the event's " + field + " is missing or invalid", cause);
        this.field = field;
    }

    String field() {
        return field;
    }
}
