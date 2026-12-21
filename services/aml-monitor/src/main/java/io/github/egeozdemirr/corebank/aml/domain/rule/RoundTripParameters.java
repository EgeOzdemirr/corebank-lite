package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * R06, round trip: a transfer of at least {@code minimumAmount} to another account, of which at least
 * {@code minimumReturnedShare} comes back from that same account within {@code window}.
 */
public record RoundTripParameters(Duration window, Ratio minimumReturnedShare, Money minimumAmount)
        implements RuleParameters {

    public static final RuleId RULE = new RuleId("R06");

    public RoundTripParameters {
        Durations.positive(window, "window");
        Objects.requireNonNull(minimumReturnedShare, "minimumReturnedShare");
        Objects.requireNonNull(minimumAmount, "minimumAmount");
    }

    @Override
    public RuleId ruleId() {
        return RULE;
    }

    @Override
    public List<Parameter> values() {
        return List.of(new Parameter("window", window),
                new Parameter("minimum-returned-share", minimumReturnedShare),
                new Parameter("minimum-amount", minimumAmount));
    }
}
