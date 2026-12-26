package io.github.egeozdemirr.corebank.audit.domain.viewing;

/**
 * Why somebody reads audit records (ADR-0021): a code, never free text, which could name a person. It is recorded with
 * the read, so a new reason is a change of this list.
 */
public enum ReadReason {
    /** An auditor draws or follows a sample. */
    AUDIT_SAMPLING,
    /** An incident, a complaint or a finding is looked into. */
    INVESTIGATION,
    /** An evidence pack's digest is compared with the trail (ADR-0034). */
    EVIDENCE_VERIFICATION
}
