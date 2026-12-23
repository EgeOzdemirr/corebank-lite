package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriageRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Decides which alerts enter a case together (ADR-0032): a new alert, and with a sanctions alert every other alert on
 * the same account and listed entry. A match is examined by one unclosed case at a time.
 */
@Service
public class CaseAlerts {

    private final TriagedAlerts alerts;
    private final SanctionsRepeats repeats;

    public CaseAlerts(TriagedAlerts alerts, SanctionsRepeats repeats) {
        this.alerts = alerts;
        this.repeats = repeats;
    }

    /** Locks the alert and its match until the transaction ends. */
    @Transactional
    public Joining joining(AlertId id) {
        Optional<MatchGroupingKey> match = alerts.find(id).orElseThrow(() -> TriageRefusedException.noAlert(id))
                .groupingKey();
        match.ifPresent(repeats::lock);
        TriagedAlert alert = alerts.findForChange(id).orElseThrow(() -> TriageRefusedException.noAlert(id));
        alert.requireNew();
        if (match.flatMap(repeats::unclosedCaseOf).isPresent()) {
            throw CaseRefusedException.matchAwaitsClosure();
        }
        return new Joining(alert.alert().accountId(), alert.customer(),
                match.map(repeats::outsideCases).orElse(List.of(id)));
    }

    /** Alerts that enter a case together, all on one account. */
    public record Joining(AccountId account, Optional<CustomerId> customer, List<AlertId> alerts) {

        public Joining {
            alerts = List.copyOf(alerts);
        }
    }
}
