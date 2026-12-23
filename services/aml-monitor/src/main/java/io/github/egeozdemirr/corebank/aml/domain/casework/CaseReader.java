package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.util.Objects;

/**
 * Someone who wants to open what a case protects.
 *
 * @param oversees whether their role lets them open it in every case, without working on it
 * @param audits   whether they open it as an auditor, who takes a sample of decisions again and does nothing else here
 */
public record CaseReader(StaffId staff, boolean oversees, boolean audits) {

    public CaseReader {
        Objects.requireNonNull(staff, "staff");
    }

    /** Someone of the AML staff. */
    public CaseReader(StaffId staff, boolean oversees) {
        this(staff, oversees, false);
    }

    public static CaseReader auditor(StaffId staff) {
        return new CaseReader(staff, true, true);
    }

    /** An auditor has one reason, so that the audit trail never shows them as if they had worked on a case. */
    public void requireOwnReason(RevealReason reason) {
        if (audits && reason != RevealReason.AUDIT_SAMPLING) {
            throw CaseRefusedException.notAnAuditorsReason();
        }
    }
}
