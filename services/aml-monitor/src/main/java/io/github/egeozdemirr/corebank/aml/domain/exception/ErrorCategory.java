package io.github.egeozdemirr.corebank.aml.domain.exception;

/**
 * Coarse classification of a domain failure. The API layer maps each category to one HTTP status, so a new
 * exception only has to pick a category and never requires a change to the global error handler.
 */
public enum ErrorCategory {
    /** The caller has to say something they did not, or says something they may not. */
    INVALID_REQUEST,
    NOT_FOUND,
    RULE_VIOLATION,
    /** The request contradicts the current state, for example approving what is already decided. */
    CONFLICT,
    /** The caller is known but may not do this, for example approve their own proposal. */
    FORBIDDEN
}
