package io.github.egeozdemirr.corebank.itgc.domain.exception;

/**
 * Coarse classification of a domain failure. The API maps each category to one HTTP status, so a new exception only
 * picks a category and never changes the error handler.
 */
public enum ErrorCategory {
    NOT_FOUND,
    RULE_VIOLATION,
    /** The request contradicts the current state, for example deciding what is already decided. */
    CONFLICT,
    /** The caller is known but may not do this, for example decide on their own access. */
    FORBIDDEN
}
