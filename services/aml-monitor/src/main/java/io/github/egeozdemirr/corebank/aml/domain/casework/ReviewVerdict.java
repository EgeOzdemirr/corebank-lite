package io.github.egeozdemirr.corebank.aml.domain.casework;

/** What a supervisor says about a sampled dismissal (ADR-0032, K10). */
public enum ReviewVerdict {
    UPHELD,
    /** The alert goes back to the queue, and from there only into a case. */
    OVERTURNED
}
