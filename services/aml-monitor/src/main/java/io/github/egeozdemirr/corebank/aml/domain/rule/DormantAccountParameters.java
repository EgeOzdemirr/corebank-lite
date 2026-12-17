package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/** R03, dormant account: a transfer of at least {@code minimumAmount} after {@code quietPeriod} without any. */
public record DormantAccountParameters(Duration quietPeriod, Money minimumAmount) implements RuleParameters {

    public static final RuleId RULE = new RuleId("R03");

    public DormantAccountParameters {
        Durations.positive(quietPeriod, "quietPeriod");
        Objects.requireNonNull(minimumAmount, "minimumAmount");
    }

    @Override
    public RuleId ruleId() {
        return RULE;
    }

    @Override
    public List<Parameter> values() {
        return List.of(new Parameter("quiet-period", quietPeriod), new Parameter("minimum-amount", minimumAmount));
    }
}
