package io.github.egeozdemirr.corebank.aml.domain.staff;

import java.util.Objects;

/**
 * Someone who wants to open what the AML record protects: notes, parties, or the keys of an evidence pack.
 *
 * @param oversees whether their role lets them open it in every case, without working on it
 * @param audits   whether they open it as an auditor, who takes a sample of decisions again and does nothing else here
 */
public record DataReader(StaffId staff, boolean oversees, boolean audits) {

    public DataReader {
        Objects.requireNonNull(staff, "staff");
    }

    /** Someone of the AML staff. */
    public DataReader(StaffId staff, boolean oversees) {
        this(staff, oversees, false);
    }

    public static DataReader auditor(StaffId staff) {
        return new DataReader(staff, true, true);
    }

    /** An auditor has one reason, so that the audit trail never shows them as if they had worked on a case. */
    public void requireOwnReason(RevealReason reason) {
        if (audits && reason != RevealReason.AUDIT_SAMPLING) {
            throw new AuditReasonRequiredException();
        }
    }
}
