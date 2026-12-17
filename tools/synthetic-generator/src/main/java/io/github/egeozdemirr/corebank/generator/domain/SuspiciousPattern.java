package io.github.egeozdemirr.corebank.generator.domain;

/**
 * The patterns the generator hides among normal traffic, each named after the monitoring rule that is meant to find
 * it (ADR-0028). The rule ids are labels for the evaluation; the generator knows no rule's parameters.
 */
public enum SuspiciousPattern {
    /** Several transfers just under the approval threshold within a day. */
    STRUCTURING("R01"),
    /** Most of a large incoming amount leaves the account again within hours. */
    PASS_THROUGH("R02"),
    /** A large transfer from an account that was quiet for months. */
    DORMANT_ACCOUNT("R03"),
    /** A large transfer in the first days of a new account. */
    NEW_ACCOUNT("R04");

    private final String ruleId;

    SuspiciousPattern(String ruleId) {
        this.ruleId = ruleId;
    }

    public String ruleId() {
        return ruleId;
    }
}
