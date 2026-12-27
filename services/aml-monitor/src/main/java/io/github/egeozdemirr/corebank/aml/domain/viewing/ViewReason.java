package io.github.egeozdemirr.corebank.aml.domain.viewing;

/**
 * Why somebody looks at alerts, cases, the whitelist or a risk score (ADR-0038): a code, never free text, which could
 * name a person. It is recorded with the view, so a new reason is a change of this list and of the event's schema.
 */
public enum ViewReason {

    /** The case is in the viewer's hands. Only {@link Viewer} finds this, from the assignment; nobody may claim it. */
    ASSIGNED_CASE,

    /** Work on the queues: an alert to triage, a case to take on, a match to whitelist. */
    CASEWORK,

    /** Somebody else's decision or proposal is checked. */
    DECISION_REVIEW,

    /** An incident, a finding or a suspicion is looked into; checks of the system itself use it too. */
    INVESTIGATION,

    /** An auditor takes a sample of decisions again. Theirs alone, and their only one. */
    AUDIT_SAMPLING
}
