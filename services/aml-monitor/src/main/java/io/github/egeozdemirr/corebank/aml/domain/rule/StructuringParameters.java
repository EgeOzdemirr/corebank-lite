package io.github.egeozdemirr.corebank.aml.domain.rule;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * R01, structuring: at least {@code minimumTransfers} transfers from one account within {@code window}, each just below
 * the reporting threshold: from {@code bandFrom} (inclusive) to {@code bandUntil} (exclusive) of it.
 */
public record StructuringParameters(
        Money threshold, Ratio bandFrom, Ratio bandUntil, Duration window, int minimumTransfers)
        implements RuleParameters {

    public static final RuleId RULE = new RuleId("R01");
    private static final int FEWEST_TRANSFERS = 2;

    public StructuringParameters {
        Objects.requireNonNull(threshold, "threshold");
        Objects.requireNonNull(bandFrom, "bandFrom");
        Objects.requireNonNull(bandUntil, "bandUntil");
        if (!bandFrom.isBelow(bandUntil)) {
            throw new IllegalArgumentException("bandFrom lies below bandUntil");
        }
        Durations.positive(window, "window");
        if (minimumTransfers < FEWEST_TRANSFERS) {
            throw new IllegalArgumentException("structuring needs at least two transfers");
        }
    }

    @Override
    public RuleId ruleId() {
        return RULE;
    }

    @Override
    public List<Parameter> values() {
        return List.of(new Parameter("threshold", threshold), new Parameter("band-from", bandFrom),
                new Parameter("band-until", bandUntil), new Parameter("window", window),
                new Parameter("minimum-transfers", minimumTransfers));
    }
}
