package io.github.egeozdemirr.corebank.audit.domain.verification;

/** Why the audit chain is broken at a record (ADR-0011). */
public enum BreakReason {

    /** A record is missing: the sequence numbers are not consecutive. */
    SEQUENCE_GAP,

    /** The record does not point to the hash of the record before it. */
    PREVIOUS_HASH_MISMATCH,

    /** The record's content or hash was changed after it was written. */
    RECORD_HASH_MISMATCH,

    /** The last record is not the one the chain head names: records were removed from or added to the end. */
    HEAD_MISMATCH
}
