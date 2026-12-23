package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.alert.NameBasedUuid;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.SanctionsScreeningParameters;
import java.time.Instant;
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
                .map(match -> new SanctionsAlert(alertOn(party,
                        AlertId.of(rule.reference(), party.account(), party.event())), match));
    }

    /**
     * Every listed entry the holder's stored name matches, each as an alert of its own at the given time: a changed
     * list may name the holder in more than one entry, and the one matched best may be known already. The opening is
     * the event that gave the name.
     */
    List<SanctionsAlert> screenHolder(AccountHolder holder, Instant at) {
        ScreenedParty party = new ScreenedParty(holder.opening(), at, holder.account(), List.of(),
                Money.zero(holder.currency()), holder.name());
        return screening.matches(holder.name().value(), threshold).stream()
                .map(match -> new SanctionsAlert(alertOn(party, rescreeningAlertId(holder, match)), match))
                .toList();
    }

    /** The list version is part of the id: an entry changed twice is two alerts, a repeated run is one. */
    private AlertId rescreeningAlertId(AccountHolder holder, SanctionsMatch match) {
        return new AlertId(NameBasedUuid.of("alert\nrule=" + rule.reference() + "\naccount=" + holder.account()
                + "\nevent=" + holder.opening() + "\nlist=" + match.listVersion() + "\nentry=" + match.entry() + "\n"));
    }

    private Alert alertOn(ScreenedParty party, AlertId alertId) {
        DetectionWindow window = new DetectionWindow(party.occurredAt(), party.occurredAt());
        Money noThreshold = Money.zero(party.amount().currency());
        return new Alert(alertId, rule.reference(), rule.digest(), party.account(), List.of(party.event()),
                party.transfers(), window, party.transfers().size(), party.amount(), noThreshold, rule.weight(),
                party.occurredAt());
    }
}
