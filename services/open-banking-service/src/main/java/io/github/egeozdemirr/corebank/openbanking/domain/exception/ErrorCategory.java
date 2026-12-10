package io.github.egeozdemirr.corebank.openbanking.domain.exception;

/**
 * Coarse classification of a domain failure. The API layer maps each category to one HTTP status, so a new
 * exception only has to pick a category and never requires a change to the global error handler.
 */
public enum ErrorCategory {
    INVALID_INPUT,
    NOT_FOUND,
    /** The consent does not allow what is asked: another scope, or not authorised and valid now. */
    FORBIDDEN,
    /** The request contradicts the consent's current state. */
    CONFLICT,
    /** A service this one depends on did not answer; the request may be repeated later. */
    UNAVAILABLE
}
