package io.github.egeozdemirr.corebank.kafkasetup;

import java.util.Objects;
import java.util.stream.Stream;

/** The set-up cannot go on; the message says why, one line per cause, and holds no password. */
public class SetupException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public SetupException(String message) {
        super(message);
    }

    public SetupException(String message, Throwable cause) {
        super(message, cause);
    }

    boolean isCausedBy(Class<? extends Throwable> type) {
        return Stream.iterate(getCause(), Objects::nonNull, Throwable::getCause).anyMatch(type::isInstance);
    }
}
