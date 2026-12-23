package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.aml.domain.exception.ErrorCategory;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertPartyState;
import java.io.Serial;

/** Something a case's state, or who asks for it, does not allow (ADR-0032). */
public final class CaseRefusedException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;
    private static final String NOT_ASSIGNED = "CASE_NOT_ASSIGNED_TO_YOU";

    private CaseRefusedException(ErrorCategory category, String errorCode, String message) {
        super(category, errorCode, message);
    }

    public static CaseRefusedException noCase(CaseId id) {
        return new CaseRefusedException(ErrorCategory.NOT_FOUND, "CASE_NOT_FOUND", "No case " + id);
    }

    public static CaseRefusedException otherCustomer() {
        return new CaseRefusedException(ErrorCategory.RULE_VIOLATION, "ALERT_OF_OTHER_CUSTOMER",
                "A case collects alerts on one customer's accounts, as far as their openings have arrived");
    }

    /** The case is not closed, or was closed before packs were made. */
    public static CaseRefusedException noEvidencePack() {
        return new CaseRefusedException(ErrorCategory.NOT_FOUND, "EVIDENCE_PACK_NOT_FOUND",
                "The case has no evidence pack; one is made when a case is closed");
    }

    /** Destroyed at the end of the retention period, or the pack is older than encrypted parts. */
    public static CaseRefusedException noEvidenceKey() {
        return conflict("EVIDENCE_KEY_NOT_KEPT", "This key of the case's evidence pack is not kept (any more)");
    }

    static CaseRefusedException notAnAuditorsReason() {
        return new CaseRefusedException(ErrorCategory.RULE_VIOLATION, "AUDIT_REASON_REQUIRED",
                "Auditors open evidence for AUDIT_SAMPLING only");
    }

    public static CaseRefusedException transferNotExamined() {
        return new CaseRefusedException(ErrorCategory.NOT_FOUND, "TRANSFER_NOT_IN_CASE",
                "No alert of the case names this transfer");
    }

    /** Erased, never captured, or not kept yet. */
    public static CaseRefusedException noParties(AlertPartyState state) {
        return conflict("PARTIES_NOT_KEPT", "The transfer's parties are " + state);
    }

    static CaseRefusedException notReadable() {
        return new CaseRefusedException(ErrorCategory.FORBIDDEN, NOT_ASSIGNED,
                "A case's parties and notes are opened by its assigned analyst or by a supervisor");
    }

    static CaseRefusedException reasonOfAnotherOutcome(ClosureReason reason, ClosureOutcome outcome) {
        return new CaseRefusedException(ErrorCategory.RULE_VIOLATION, "REASON_OF_ANOTHER_OUTCOME",
                reason + " is no reason for " + outcome);
    }

    static CaseRefusedException notWorkedOn(CaseStatus status) {
        return conflict("CASE_NOT_WORKED_ON", "The case is " + status + "; nothing can be added to it");
    }

    static CaseRefusedException alreadyAssigned() {
        return conflict("CASE_ALREADY_ASSIGNED", "The case is already assigned to you");
    }

    static CaseRefusedException notUnderReview() {
        return conflict("CASE_NOT_UNDER_REVIEW", "A closure is proposed for a case under review");
    }

    static CaseRefusedException noReportDrafted() {
        return conflict("NO_REPORT_DRAFTED", "The case has not concluded that a report is needed");
    }

    static CaseRefusedException noClosureProposed() {
        return conflict("NO_CLOSURE_PROPOSED", "The case has no proposed closure to decide on");
    }

    static CaseRefusedException changedMeanwhile() {
        return conflict("CASE_CHANGED", "The case has changed since the version you decided on; read it again");
    }

    static CaseRefusedException notAssignee() {
        return new CaseRefusedException(ErrorCategory.FORBIDDEN, NOT_ASSIGNED,
                "Only the assigned analyst proposes a closure");
    }

    static CaseRefusedException ownWork() {
        return new CaseRefusedException(ErrorCategory.FORBIDDEN, "CASE_SELF_APPROVAL",
                "A closure is decided by someone who has not worked on the case");
    }

    private static CaseRefusedException conflict(String errorCode, String message) {
        return new CaseRefusedException(ErrorCategory.CONFLICT, errorCode, message);
    }
}
