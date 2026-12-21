package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.RoundTripParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * R06, round trip (A to B to A): a transfer of at least {@code minimum-amount} leaves the account, and transfers from
 * that same account bring back at least {@code minimum-returned-share} of it within the window. The transfer that
 * completes the share raises the alert, on the account the money left and came back to; the threshold is that share
 * of the amount sent, and the total what came back. Longer cycles (A to B to C to A) are a known blind spot: the
 * rule sees one account at a time, and the money comes back from another account than it went to.
 */
public final class RoundTripRule implements TransactionRule {

    private final RuleDefinition definition;
    private final RoundTripParameters parameters;

    RoundTripRule(RuleDefinition definition, RoundTripParameters parameters) {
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
        return latest instanceof Movement transfer
                ? closedBy(transfer, UnalertedMovements.withLatest(before, ruleId(), transfer))
                : Optional.empty();
    }

    /** The round trip the latest transfer closes, its money sent or brought back, if it closes one. */
    private Optional<Match> closedBy(Movement latest, List<Movement> known) {
        return known.stream()
                .filter(sent -> sent.isOutgoing() && sent.counterparty() != null)
                .filter(sent -> sent.isAtLeast(parameters.minimumAmount()))
                .flatMap(sent -> returned(sent, known, latest).stream())
                .findFirst();
    }

    private Optional<Match> returned(Movement sent, List<Movement> known, Movement latest) {
        Instant until = sent.at().plus(parameters.window());
        List<Movement> back = known.stream()
                .filter(coming -> coming.isIncoming() && coming.isWith(sent.counterparty()))
                .filter(coming -> coming.amount().sameCurrencyAs(sent.amount()))
                .filter(coming -> coming.at().isAfter(sent.at()) && !coming.at().isAfter(until))
                .toList();
        boolean latestTakesPart = sent.equals(latest) || back.contains(latest);
        Money required = sent.amount().times(parameters.minimumReturnedShare());
        Money returned = back.stream().map(Movement::amount).reduce(Money.zero(required.currency()), Money::plus);
        if (back.isEmpty() || !latestTakesPart || returned.isBelow(required)) {
            return Optional.empty();
        }
        List<AccountActivity> triggering = Stream.concat(Stream.of(sent), back.stream())
                .map(AccountActivity.class::cast).toList();
        return Optional.of(new Match(triggering, new DetectionWindow(sent.at(), back.getLast().at()), back,
                required));
    }
}
