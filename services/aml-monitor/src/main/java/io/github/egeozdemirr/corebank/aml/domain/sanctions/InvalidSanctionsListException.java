package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.io.Serial;

/**
 * A sanctions list that cannot be put in force as it is: the service does not start with it, as with an invalid rule
 * parameter (ADR-0031). The message names the source and the broken rule.
 */
public final class InvalidSanctionsListException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public InvalidSanctionsListException(String message) {
        super(message);
    }

    public InvalidSanctionsListException(String message, Throwable cause) {
        super(message, cause);
    }
}
