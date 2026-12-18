package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import java.util.List;
import java.util.Objects;

/**
 * What a rule found: the activities that triggered it, the time it looked at, the transfers it counted and the
 * threshold they reached. The window ends at the latest triggering activity, which is when the match was detected.
 */
public record Match(List<AccountActivity> triggering, DetectionWindow window, List<Movement> counted,
                    Money threshold) {

    public Match {
        Objects.requireNonNull(triggering, "triggering");
        triggering = List.copyOf(triggering.stream().distinct().sorted(AccountActivity.CHRONOLOGICAL).toList());
        counted = List.copyOf(Objects.requireNonNull(counted, "counted"));
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(threshold, "threshold");
        if (triggering.isEmpty()) {
            throw new IllegalArgumentException("a match has the activities that triggered it");
        }
    }

    /** The alert of this match under the rule version, with the version's weight as its score. */
    public Alert toAlert(RuleDefinition rule, AccountId account) {
        return new Alert(AlertId.of(rule.reference(), account, window), rule.reference(), rule.digest(), account,
                triggeringEvents(), transfers(), window, counted.size(), total(), threshold, rule.weight(),
                window.until());
    }

    private List<EventId> triggeringEvents() {
        return triggering.stream().map(AccountActivity::eventId).distinct().toList();
    }

    private List<TransferId> transfers() {
        return triggering.stream()
                .filter(Movement.class::isInstance)
                .map(activity -> ((Movement) activity).transferId())
                .distinct()
                .toList();
    }

    private Money total() {
        return counted.stream().map(Movement::amount).reduce(Money.zero(threshold.currency()), Money::plus);
    }
}
