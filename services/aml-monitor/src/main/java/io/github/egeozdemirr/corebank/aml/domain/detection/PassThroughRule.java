package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.PassThroughParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * R02, pass-through: a transfer of at least {@code minimum-incoming} arrives, and transfers out of the account within
 * the window after it add up to at least {@code minimum-outgoing-share} of it. The transfer that completes the share
 * raises the alert; the threshold is that share of the incoming amount, and the total what left.
 */
public final class PassThroughRule implements TransactionRule {

    private final RuleDefinition definition;
    private final PassThroughParameters parameters;

    PassThroughRule(RuleDefinition definition, PassThroughParameters parameters) {
        this.definition = RuleParametersCheck.own(definition, parameters);
        this.parameters = parameters;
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
        if (!(latest instanceof Movement transfer)) {
            return Optional.empty();
        }
        List<Movement> known = Stream.concat(before.unalerted(ruleId()).stream()
                        .filter(earlier -> !earlier.equals(transfer)), Stream.of(transfer))
                .sorted(AccountActivity.CHRONOLOGICAL)
                .toList();
        return known.stream()
                .filter(incoming -> incoming.isIncoming() && incoming.isAtLeast(parameters.minimumIncoming()))
                .flatMap(incoming -> passedThrough(incoming, known, transfer).stream())
                .findFirst();
    }

    private Optional<Match> passedThrough(Movement incoming, List<Movement> known, Movement latest) {
        Instant until = incoming.at().plus(parameters.window());
        List<Movement> outgoing = known.stream()
                .filter(leaving -> leaving.isOutgoing() && leaving.amount().sameCurrencyAs(incoming.amount()))
                .filter(leaving -> leaving.at().isAfter(incoming.at()) && !leaving.at().isAfter(until))
                .toList();
        boolean latestTakesPart = incoming.equals(latest) || outgoing.contains(latest);
        Money required = incoming.amount().times(parameters.minimumOutgoingShare());
        Money left = outgoing.stream().map(Movement::amount).reduce(Money.zero(required.currency()), Money::plus);
        if (outgoing.isEmpty() || !latestTakesPart || left.isBelow(required)) {
            return Optional.empty();
        }
        List<AccountActivity> triggering = Stream.concat(Stream.of(incoming), outgoing.stream())
                .map(AccountActivity.class::cast).toList();
        return Optional.of(new Match(triggering, new DetectionWindow(incoming.at(), outgoing.getLast().at()),
                outgoing, required));
    }
}
