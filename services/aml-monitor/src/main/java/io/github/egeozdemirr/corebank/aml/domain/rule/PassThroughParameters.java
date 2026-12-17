package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * R02, pass-through: an incoming transfer of at least {@code minimumIncoming}, of which at least
 * {@code minimumOutgoingShare} leaves the account again within {@code window}.
 */
public record PassThroughParameters(Duration window, Ratio minimumOutgoingShare, Money minimumIncoming)
        implements RuleParameters {

    public static final RuleId RULE = new RuleId("R02");

    public PassThroughParameters {
        Durations.positive(window, "window");
        Objects.requireNonNull(minimumOutgoingShare, "minimumOutgoingShare");
        Objects.requireNonNull(minimumIncoming, "minimumIncoming");
    }

    @Override
    public RuleId ruleId() {
        return RULE;
    }

    @Override
    public List<Parameter> values() {
        return List.of(new Parameter("window", window),
                new Parameter("minimum-outgoing-share", minimumOutgoingShare),
                new Parameter("minimum-incoming", minimumIncoming));
    }
}
