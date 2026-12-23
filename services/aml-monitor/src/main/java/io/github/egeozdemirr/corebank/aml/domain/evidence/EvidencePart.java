package io.github.egeozdemirr.corebank.aml.domain.evidence;

/**
 * What a pack holds encrypted, each part in a file and under a key of its own (ADR-0034), because they are kept for
 * different times and opened by different people.
 */
public enum EvidencePart {

    /** Why the case was decided as it was: kept as long as the case record, opened by auditors too. */
    NOTES,
    /** Names and IBANs: kept as long as the parties of the case's transfers, never opened by auditors. */
    PARTIES
}
