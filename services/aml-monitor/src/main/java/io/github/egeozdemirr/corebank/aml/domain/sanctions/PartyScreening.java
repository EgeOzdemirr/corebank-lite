package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.alert.NameBasedUuid;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.SanctionsScreeningParameters;
import java.util.List;
import java.util.Objects;

/**
 * Rule R05 (ADR-0031): every listed entry a name reaches the version's match threshold against is an alert on the
 * account the name belongs to, at the time the name was screened: when the event that gave it occurred, or when it is
 * screened again. The alert names that event and its transfer, if any; it has no amount threshold, so its threshold
 * amount is zero. Each event's name is judged on its own: the account's history plays no part. Another payment to the
 * same party is another alert, because each payment to a listed party is a breach of its own; the alerts on one account
 * and entry share a {@link MatchGroupingKey}.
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

    /**
     * An alert for each entry the name matches, in the lists' order: whether it is one listed person or another is a
     * decision per entry, so none may hide behind a better match.
     */
    public List<SanctionsAlert> screen(ScreenedParty party) {
        return screening.matches(party.name().value(), threshold).stream()
                .map(match -> new SanctionsAlert(alertOn(party, alertIdOf(party, match)), match))
                .toList();
    }

    /**
     * The same event's match with the same entry of the same list version is one alert, whether detection or a
     * re-screening finds it; an entry changed since is another one.
     */
    private AlertId alertIdOf(ScreenedParty party, SanctionsMatch match) {
        return new AlertId(NameBasedUuid.of("alert\nrule=" + rule.reference() + "\naccount=" + party.account()
                + "\nevent=" + party.event() + "\nlist=" + match.listVersion() + "\nentry=" + match.entry() + "\n"));
    }

    private Alert alertOn(ScreenedParty party, AlertId alertId) {
        DetectionWindow window = new DetectionWindow(party.occurredAt(), party.occurredAt());
        Money noThreshold = Money.zero(party.amount().currency());
        return new Alert(alertId, rule.reference(), rule.digest(), party.account(), List.of(party.event()),
                party.transfers(), window, party.transfers().size(), party.amount(), noThreshold, rule.weight(),
                party.occurredAt());
    }
}
