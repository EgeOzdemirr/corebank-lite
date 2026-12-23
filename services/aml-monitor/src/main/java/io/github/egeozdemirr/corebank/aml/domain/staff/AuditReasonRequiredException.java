package io.github.egeozdemirr.corebank.aml.domain.staff;

import io.github.egeozdemirr.corebank.aml.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.aml.domain.exception.ErrorCategory;
import java.io.Serial;

/** An auditor asked for a note with a reason that belongs to the AML staff (ADR-0030, ADR-0034). */
public final class AuditReasonRequiredException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    AuditReasonRequiredException() {
        super(ErrorCategory.RULE_VIOLATION, "AUDIT_REASON_REQUIRED",
                "Auditors open notes for " + RevealReason.AUDIT_SAMPLING + " only");
    }
}
