package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseChange;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStatus;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Puts repeats of a sanctions match into the case that examines it (ADR-0031, ADR-0032), so that a customer who is paid
 * every day gives an analyst one case and not one alert a day. A case whose closure waits for a supervisor takes them
 * too: they say nothing the case does not examine already, and would otherwise hold up its closure for good.
 */
@Service
public class CollectRepeatsService {

    private final SanctionsRepeats repeats;
    private final Cases cases;
    private final CaseRecord record;
    private final CaseworkEvents events;
    private final Clock clock;

    public CollectRepeatsService(SanctionsRepeats repeats, Cases cases, CaseRecord record, CaseworkEvents events,
                                 Clock clock) {
        this.repeats = repeats;
        this.cases = cases;
        this.record = record;
        this.events = events;
        this.clock = clock;
    }

    /** Called in the transaction that stores an alert on the match. */
    @Transactional
    public void collect(MatchGroupingKey match) {
        repeats.lock(match);
        repeats.unclosedCaseOf(match).flatMap(cases::findForChange)
                .filter(found -> found.status() != CaseStatus.CLOSED)
                .ifPresent(found -> collectInto(found, repeats.outsideCases(match)));
    }

    private void collectInto(AmlCase examining, List<AlertId> waiting) {
        if (!waiting.isEmpty()) {
            CaseChange collected = examining.collectRepeats(waiting, clock.instant());
            record.add(collected, Optional.empty());
            events.changed(collected);
        }
    }
}
