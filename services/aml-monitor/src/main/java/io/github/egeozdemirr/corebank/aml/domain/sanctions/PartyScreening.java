package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.SanctionsScreeningParameters;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Rule R05 (ADR-0031): a name that reaches the version's match threshold against a listed entry is an alert on the
 * account the name belongs to, at the time of the event that gave the name. The alert names that event and its
 * transfer, if any; it has no amount threshold, so its threshold amount is zero. Each event's name is judged once, on
 * its own: the account's history plays no part. Another payment to the same party is another alert, because each
 * payment to a listed party is a breach of its own; the alerts share a {@link MatchGroupingKey}.
 */
public final class PartyScreening {

    private final RuleDefinition rule;
    private final MatchThreshold threshold;
    private final SanctionsScreening screening;

    public PartyScreening(RuleDefinition rule, SanctionsScreening screening) {
        this.rule = Objects.requireNonNull(rule, "rule");
        this.screening = Objects.requireNonNull(screening, "screening");
        if (!(rule.parameters() instanceof SanctionsScreeningParameters parameters)) {
            throw new IllegalArgumentException("Party screening needs R05's parameters, not " + rule.ruleId() + "'s");
        }
        this.threshold = parameters.matchThreshold();
    }

    public Optional<SanctionsAlert> screen(ScreenedParty party) {
        return screening.bestMatch(party.name().value(), threshold)
                .map(match -> new SanctionsAlert(alertOn(party), match));
    }

    private Alert alertOn(ScreenedParty party) {
        DetectionWindow window = new DetectionWindow(party.occurredAt(), party.occurredAt());
        return new Alert(AlertId.of(rule.reference(), party.account(), party.event()), rule.reference(),
                rule.digest(), party.account(), List.of(party.event()), party.transfers(), window,
                party.transfers().size(), party.amount(), Money.zero(party.amount().currency()), rule.weight(),
                party.occurredAt());
    }
}
