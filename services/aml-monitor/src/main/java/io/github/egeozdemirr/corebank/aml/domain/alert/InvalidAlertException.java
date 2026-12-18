package io.github.egeozdemirr.corebank.aml.domain.alert;

import java.io.Serial;

/**
 * An alert event that can never be stored: it goes to the dead-letter topic (ADR-0010). The message names the broken
 * rule, never a value of the event.
 */
public final class InvalidAlertException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public InvalidAlertException(String message) {
        super(message);
    }

    public InvalidAlertException(String message, Throwable cause) {
        super(message, cause);
    }
}
