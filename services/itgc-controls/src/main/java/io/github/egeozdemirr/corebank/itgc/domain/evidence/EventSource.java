package io.github.egeozdemirr.corebank.itgc.domain.evidence;

/** What the controls over events test: the events of one kind of decision, whatever topics they come on. */
public enum EventSource {
    /** Posted and reversed transfers of P1. */
    TRANSFERS,
    /** Every step of the monitoring's cases. */
    CASES,
    /** Decisions about alerts outside a case. */
    ALERT_TRIAGE,
    /** What the monitoring says it deleted at the end of a retention period. */
    DELETIONS
}
