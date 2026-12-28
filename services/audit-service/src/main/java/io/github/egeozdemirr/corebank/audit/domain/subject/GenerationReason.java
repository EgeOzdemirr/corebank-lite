package io.github.egeozdemirr.corebank.audit.domain.subject;

/** Why the subject index was built (ADR-0039). */
public enum GenerationReason {

    /** There was none. */
    INITIAL,

    /** Other fields name a subject now. */
    RULES_CHANGED,

    /** The key of the subjects' hashes is another one, so nothing can be found by the old hashes any more. */
    KEY_CHANGED,

    /** Somebody asked for it, for example after the index was found not to match the chain. */
    REBUILD_REQUESTED
}
