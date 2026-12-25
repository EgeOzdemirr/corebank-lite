package io.github.egeozdemirr.corebank.itgc.domain.control;

/** A version of the audit period is configured differently from how it was registered. */
public class AuditPeriodConflictException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public AuditPeriodConflictException(int version) {
        super("the audit period v" + version + " was registered with another start or rationale;"
                + " a changed period needs a new version");
    }
}
