package io.github.egeozdemirr.corebank.generator.domain;

/**
 * The patterns the generator hides among normal traffic, each with the monitoring rule it concerns (ADR-0028). The
 * first five are the rules' own patterns, which the rule is meant to find. The others are known blind spots: suspicious
 * behaviour that gets past the rule by design, labelled {@link Expectation#EXPECTED_MISS} and reported apart from the
 * rules' precision and recall (docs/aml-evaluation.md). The rule ids are labels for the evaluation; the generator knows
 * no rule's parameters.
 */
public enum SuspiciousPattern {
    /** Several transfers just under the approval threshold within a day. */
    STRUCTURING(RuleIds.STRUCTURING),
    /** Most of a large incoming amount leaves the account again within hours. */
    PASS_THROUGH(RuleIds.PASS_THROUGH),
    /** A large transfer from an account that was quiet for months. */
    DORMANT_ACCOUNT(RuleIds.DORMANT_ACCOUNT),
    /** A large transfer in the first days of a new account. */
    NEW_ACCOUNT(RuleIds.NEW_ACCOUNT),
    /** A large amount sent to another account, most of which comes back from it within one to three days. */
    ROUND_TRIP(RuleIds.ROUND_TRIP),
    SANCTIONED_PARTY(RuleIds.SANCTIONS_SCREENING),
    /** Structuring's transfers, spread so far apart that no day holds more than one. */
    STRUCTURING_OVER_A_LONGER_WINDOW(RuleIds.STRUCTURING),
    /** Structuring's transfers within a day, split among one customer's accounts. */
    STRUCTURING_ACROSS_ACCOUNTS(RuleIds.STRUCTURING),
    /** Structuring's transfers within a day, each further below the approval threshold. */
    STRUCTURING_BELOW_THE_BAND(RuleIds.STRUCTURING),
    /** Most of a large incoming amount leaves again, but only days later. */
    SLOW_PASS_THROUGH(RuleIds.PASS_THROUGH),
    /** A large transfer into an account that was quiet for months, which stays there. */
    LARGE_INTO_A_DORMANT_ACCOUNT(RuleIds.DORMANT_ACCOUNT),
    /** A large transfer into an account in its first days, which stays there. */
    LARGE_INTO_A_NEW_ACCOUNT(RuleIds.NEW_ACCOUNT),
    /** A round trip through a third account: the money comes back, but from another account than it went to. */
    ROUND_TRIP_THROUGH_A_THIRD_ACCOUNT(RuleIds.ROUND_TRIP),
    /** A round trip whose money comes back from the account it went to, but only after more than three days. */
    SLOW_ROUND_TRIP(RuleIds.ROUND_TRIP);

    private final String ruleId;

    SuspiciousPattern(String ruleId) {
        this.ruleId = ruleId;
    }

    public String ruleId() {
        return ruleId;
    }

    /** A pattern and its blind spots name the same rule; an enum's constants cannot refer to its own fields. */
    private static final class RuleIds {
        static final String STRUCTURING = "R01";
        static final String PASS_THROUGH = "R02";
        static final String DORMANT_ACCOUNT = "R03";
        static final String NEW_ACCOUNT = "R04";
        static final String SANCTIONS_SCREENING = "R05";
        static final String ROUND_TRIP = "R06";
    }
}
