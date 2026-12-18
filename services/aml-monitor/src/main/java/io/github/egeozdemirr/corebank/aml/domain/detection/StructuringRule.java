package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.StructuringParameters;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * R01, structuring: at least {@code minimum-transfers} transfers out of the account within the window, each just below
 * the threshold, from {@code band-from} (inclusive) to {@code band-until} (exclusive) of it. The transfer that
 * completes the count raises the alert; the window is the one that ends with it.
 */
public final class StructuringRule implements TransactionRule {

    private final RuleDefinition definition;
    private final StructuringParameters parameters;
    private final Money bandFrom;
    private final Money bandUntil;

    StructuringRule(RuleDefinition definition, StructuringParameters parameters) {
        this.definition = RuleParametersCheck.own(definition, parameters);
        this.parameters = parameters;
        this.bandFrom = parameters.threshold().times(parameters.bandFrom());
        this.bandUntil = parameters.threshold().times(parameters.bandUntil());
    }

    @Override
    public RuleDefinition definition() {
        return definition;
    }

    @Override
    public Duration memory() {
        return parameters.window();
    }

    @Override
    public Optional<Match> evaluate(AccountHistory before, AccountActivity latest) {
        if (!(latest instanceof Movement transfer) || !isJustBelowTheThreshold(transfer)) {
            return Optional.empty();
        }
        Instant from = transfer.at().minus(parameters.window());
        Stream<Movement> earlier = before.unalerted(ruleId()).stream()
                .filter(known -> !known.equals(transfer))
                .filter(this::isJustBelowTheThreshold)
                .filter(known -> known.at().isAfter(from) && !known.at().isAfter(transfer.at()));
        List<Movement> counted = Stream.concat(earlier, Stream.of(transfer)).toList();
        if (counted.size() < parameters.minimumTransfers()) {
            return Optional.empty();
        }
        return Optional.of(new Match(List.copyOf(counted), new DetectionWindow(from, transfer.at()), counted,
                parameters.threshold()));
    }

    private boolean isJustBelowTheThreshold(Movement transfer) {
        return transfer.isOutgoing() && transfer.isAtLeast(bandFrom) && transfer.amount().isBelow(bandUntil);
    }
}
