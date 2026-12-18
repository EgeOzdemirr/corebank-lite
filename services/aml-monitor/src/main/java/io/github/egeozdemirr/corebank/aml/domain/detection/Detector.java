package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Runs every rule in force on each activity of an account (ADR-0028). An activity at or before a rule's latest alert
 * on the account is not evaluated by that rule again, and a match moves the rule's mark to its end: each transfer
 * counts towards one alert of a rule. The history remembers transfers for as long as the longest rule needs them.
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
        return new Detection(after.with(latest, memory), alerts);
    }

    /** How long transfers are remembered. */
    public Duration memory() {
        return memory;
    }
}
