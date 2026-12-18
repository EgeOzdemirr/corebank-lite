package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.rule.NewAccountParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * R04, new account: a transfer of at least {@code minimum-amount} out of an account within
 * {@code period-after-opening} of its opening. The opening and the transfer trigger the alert; the window runs from
 * the opening to the transfer. A transfer seen before its account's opening is compared again when the opening
 * arrives ({@link #needsOpening()}, ADR-0028).
 */
public final class NewAccountRule extends LargeTransferRule {

    private final Duration periodAfterOpening;

    NewAccountRule(RuleDefinition definition, NewAccountParameters parameters) {
        super(definition, parameters, parameters.minimumAmount());
        this.periodAfterOpening = parameters.periodAfterOpening();
    }

    @Override
    public boolean needsOpening() {
        return true;
    }

    @Override
    Optional<Match> evaluateLarge(AccountHistory before, Movement transfer) {
        return before.opening()
                .filter(opening -> !transfer.at().isBefore(opening.at())
                        && !transfer.at().isAfter(opening.at().plus(periodAfterOpening)))
                .map(opening -> new Match(List.of(opening, transfer), new DetectionWindow(opening.at(), transfer.at()),
                        List.of(transfer), minimumAmount()));
    }
}
