package io.github.egeozdemirr.corebank.aml.domain.casework;

/** Why a case closes with an outcome; each reason belongs to one outcome (ADR-0032). */
public enum ClosureReason implements CaseReason {
    EXPECTED_ACTIVITY(ClosureOutcome.FALSE_POSITIVE),
    NOT_THE_LISTED_PARTY(ClosureOutcome.FALSE_POSITIVE),
    DATA_ERROR(ClosureOutcome.FALSE_POSITIVE),
    SOURCE_OF_FUNDS_DOCUMENTED(ClosureOutcome.TRUE_POSITIVE_NO_REPORT),
    PURPOSE_DOCUMENTED(ClosureOutcome.TRUE_POSITIVE_NO_REPORT),
    UNEXPLAINED_ACTIVITY(ClosureOutcome.STR_DRAFTED),
    LISTED_PARTY(ClosureOutcome.STR_DRAFTED);

    private final ClosureOutcome closesWith;

    ClosureReason(ClosureOutcome closesWith) {
        this.closesWith = closesWith;
    }

    public ClosureOutcome outcome() {
        return closesWith;
    }
}
