package io.github.egeozdemirr.corebank.itgc.domain.casework;

/** What a case concluded. It decides how long the parties of its evidence pack are kept (ADR-0034). */
public enum CaseOutcome {
    FALSE_POSITIVE,
    TRUE_POSITIVE_NO_REPORT,
    STR_DRAFTED
}
