package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import java.time.Duration;
import java.util.Optional;

/**
 * One monitoring rule (ADR-0028). A new rule is a new class with its own parameter value object, added to
 * {@link TransactionRules}; its thresholds come from its {@link RuleDefinition}, never from code. A rule sees one
 * account at a time, in event time: what is known about it so far and what just happened.
 */
public interface TransactionRule {

    /** The rule version in force: its parameters, weight and digest. */
    RuleDefinition definition();

    default RuleId ruleId() {
        return definition().ruleId();
    }

    /** How long the rule needs an account's transfers after they happened; zero if it needs none. */
    Duration memory();

    /**
     * Whether the latest activity makes the rule match. Transfers already part of an alert of this rule are left out
     * of {@code before} ({@link AccountHistory#unalerted}), so each transfer counts towards one alert of a rule.
     */
    Optional<Match> evaluate(AccountHistory before, AccountActivity latest);

    /**
     * Whether a match depends on the account's opening. When the opening arrives after transfers of the account, such
     * a rule evaluates those transfers again (ADR-0028); the others are not affected by an opening.
     */
    default boolean needsOpening() {
        return false;
    }
}
