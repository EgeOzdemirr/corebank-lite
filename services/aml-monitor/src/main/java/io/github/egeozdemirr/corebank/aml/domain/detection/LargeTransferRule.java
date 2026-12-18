package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleParameters;
import java.time.Duration;
import java.util.Optional;

/**
 * A rule about one large transfer out of an account (R03, R04): only a transfer out of at least the minimum amount is
 * looked at, and the rule needs no earlier transfers remembered.
 */
abstract class LargeTransferRule implements TransactionRule {

    private final RuleDefinition definition;
    private final Money minimumAmount;

    LargeTransferRule(RuleDefinition definition, RuleParameters parameters, Money minimumAmount) {
        this.definition = RuleParametersCheck.own(definition, parameters);
        this.minimumAmount = minimumAmount;
    }

    @Override
    public final RuleDefinition definition() {
        return definition;
    }

    @Override
    public final Duration memory() {
        return Duration.ZERO;
    }

    @Override
    public final Optional<Match> evaluate(AccountHistory before, AccountActivity latest) {
        if (!(latest instanceof Movement transfer) || !transfer.isOutgoing() || !transfer.isAtLeast(minimumAmount)) {
            return Optional.empty();
        }
        return evaluateLarge(before, transfer);
    }

    /** Whether this large transfer out makes the rule match. */
    abstract Optional<Match> evaluateLarge(AccountHistory before, Movement transfer);

    final Money minimumAmount() {
        return minimumAmount;
    }
}
