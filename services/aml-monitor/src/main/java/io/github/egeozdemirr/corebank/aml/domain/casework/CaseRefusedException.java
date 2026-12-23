package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.aml.domain.exception.ErrorCategory;
import java.io.Serial;

/** Something a case's state, or who asks for it, does not allow (ADR-0032). */
public final class CaseRefusedException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    private CaseRefusedException(ErrorCategory category, String errorCode, String message) {
        super(category, errorCode, message);
    }

    public static CaseRefusedException noCase(CaseId id) {
        return new CaseRefusedException(ErrorCategory.NOT_FOUND, "CASE_NOT_FOUND", "No case " + id);
    }

    public static CaseRefusedException otherAccount() {
        return new CaseRefusedException(ErrorCategory.RULE_VIOLATION, "ALERT_ON_OTHER_ACCOUNT",
                "A case collects alerts on one account");
    }

    /** The match's case waits for a supervisor, and nothing joins it until then. */
    public static CaseRefusedException matchAwaitsClosure() {
        return conflict("MATCH_AWAITS_CLOSURE", "Another case about this sanctions match has not been closed yet");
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

    static CaseRefusedException noClosureProposed() {
        return conflict("NO_CLOSURE_PROPOSED", "The case has no proposed closure to decide on");
    }

    static CaseRefusedException changedMeanwhile() {
        return conflict("CASE_CHANGED", "The case has changed since the version you decided on; read it again");
    }

    static CaseRefusedException notAssignee() {
        return new CaseRefusedException(ErrorCategory.FORBIDDEN, "CASE_NOT_ASSIGNED_TO_YOU",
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
