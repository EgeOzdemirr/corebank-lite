package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Runs every rule in force on each activity of an account (ADR-0028). An activity at or before a rule's latest alert
 * on the account is not evaluated by that rule again, and a match moves the rule's mark to its end: each transfer
 * counts towards one alert of a rule. The history remembers transfers for as long as the longest rule needs them.
 *
 * <p>An account's opening and its transfers reach the monitor from two services, so a transfer can arrive first. When
 * the opening then arrives, the rules that need it evaluate the remembered transfers again, in event time, each as the
 * history stood before it: the alert is the one an opening in time would have raised, with the same id.
 */
public final class Detector {

    private final List<TransactionRule> rules;
    private final Duration memory;

    public Detector(List<TransactionRule> rules) {
        this.rules = List.copyOf(Objects.requireNonNull(rules, "rules"));
        this.memory = this.rules.stream().map(TransactionRule::memory).max(Duration::compareTo).orElse(Duration.ZERO);
    }

    public Detection detect(AccountHistory before, AccountActivity latest) {
        List<Alert> alerts = new ArrayList<>();
        AccountHistory after = before;
        for (TransactionRule rule : rules) {
            Optional<Match> match = before.isUnalerted(rule.ruleId(), latest.at())
                    ? rule.evaluate(before, latest) : Optional.empty();
            if (match.isPresent()) {
                alerts.add(match.get().toAlert(rule.definition(), before.account()));
                after = after.alerted(rule.ruleId(), match.get().window().until());
            }
        }
        AccountHistory recorded = after.with(latest, memory);
        if (latest instanceof AccountOpening opening && before.learnsOpeningLate(opening)) {
            return evaluateAgainAfterLateOpening(recorded, alerts);
        }
        return new Detection(recorded, alerts);
    }

    /** How long transfers are remembered. */
    public Duration memory() {
        return memory;
    }

    /** The rules that evaluate transfers again when their account's opening arrives after them. */
    public List<RuleId> rulesNeedingOpening() {
        return rules.stream().filter(TransactionRule::needsOpening).map(TransactionRule::ruleId).toList();
    }

    private Detection evaluateAgainAfterLateOpening(AccountHistory recorded, List<Alert> alertsSoFar) {
        List<Alert> lateAlerts = new ArrayList<>();
        AccountHistory history = recorded;
        Instant openedAt = recorded.opening().orElseThrow().at();
        List<Movement> sinceOpening = recorded.movements().stream()
                .filter(movement -> !movement.at().isBefore(openedAt))
                .toList();
        for (TransactionRule rule : rules) {
            if (rule.needsOpening()) {
                history = evaluateAgain(rule, history, sinceOpening, lateAlerts);
            }
        }
        List<Alert> alerts = new ArrayList<>(alertsSoFar);
        alerts.addAll(lateAlerts);
        return new Detection(history, alerts, Optional.of(new LateOpening(sinceOpening.size(), lateAlerts)));
    }

    private static AccountHistory evaluateAgain(TransactionRule rule, AccountHistory recorded,
                                                List<Movement> transfers, List<Alert> alerts) {
        AccountHistory history = recorded;
        for (Movement transfer : transfers) {
            Optional<Match> match = history.isUnalerted(rule.ruleId(), transfer.at())
                    ? rule.evaluate(history.before(transfer), transfer) : Optional.empty();
            if (match.isPresent()) {
                alerts.add(match.get().toAlert(rule.definition(), history.account()));
                history = history.alerted(rule.ruleId(), match.get().window().until());
            }
        }
        return history;
    }
}
