package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/** R04, new account: a transfer of at least {@code minimumAmount} within {@code periodAfterOpening} of opening. */
public record NewAccountParameters(Duration periodAfterOpening, Money minimumAmount) implements RuleParameters {

    public static final RuleId RULE = new RuleId("R04");

    public NewAccountParameters {
        Durations.positive(periodAfterOpening, "periodAfterOpening");
        Objects.requireNonNull(minimumAmount, "minimumAmount");
    }

    @Override
    public RuleId ruleId() {
        return RULE;
    }

    @Override
    public List<Parameter> values() {
        return List.of(new Parameter("period-after-opening", periodAfterOpening),
                new Parameter("minimum-amount", minimumAmount));
    }
}
