package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.rule.DormantAccountParameters;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * R03, dormant account: a transfer of at least {@code minimum-amount} out of an account whose latest known activity,
 * its opening or a transfer either way, is at least {@code quiet-period} earlier. An account nothing earlier is known
 * about is not called dormant. The window is the quiet time, up to the transfer; the history keeps the time of the
 * latest transfer after forgetting its details.
 */
public final class DormantAccountRule extends LargeTransferRule {

    private final Duration quietPeriod;

    DormantAccountRule(RuleDefinition definition, DormantAccountParameters parameters) {
        super(definition, parameters, parameters.minimumAmount());
        this.quietPeriod = parameters.quietPeriod();
    }

    @Override
    Optional<Match> evaluateLarge(AccountHistory before, Movement transfer) {
        return before.lastActivityBefore(transfer.at())
                .filter(previous -> Duration.between(previous, transfer.at()).compareTo(quietPeriod) >= 0)
                .map(previous -> new Match(List.of(transfer), new DetectionWindow(previous, transfer.at()),
                        List.of(transfer), minimumAmount()));
    }
}
