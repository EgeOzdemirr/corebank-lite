package io.github.egeozdemirr.corebank.aml.domain.party;

/** What is known of the parties of a transfer an alert names (ADR-0030). */
public enum AlertPartyState {
    /** Not kept yet: the hold job does it within minutes. Never stored. */
    PENDING,

    /** Kept, encrypted, until the case's retention period ends. */
    KEPT,

    /** Erased when the retention period ended; the case record stays without them. */
    ERASED,

    /**
     * Never captured: no held parties were found for the transfer before the hold would have released them, for
     * example because detection ran behind by more than the late-arrival allowance. Counted and alarmed.
     */
    UNAVAILABLE
}
