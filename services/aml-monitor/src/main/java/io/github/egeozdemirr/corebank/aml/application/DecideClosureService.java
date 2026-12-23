package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseChange;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReturnReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.casework.UndecidedAlerts;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A supervisor decides on a proposed closure (ADR-0032): approves it, or sends the case back with a reason and a note.
 * Both name the version the supervisor looked at, so nobody approves a proposal they have not seen.
 */
@Service
public class DecideClosureService {

    /** How many undecided alerts a refusal lists; it says how many there are in all. */
    private static final PageQuery LISTED = new PageQuery(0, 100);

    private final Cases cases;
    private final TriagedAlerts alerts;
    private final CaseRecord record;
    private final CaseworkEvents events;
    private final CollectRepeatsService collection;
    private final Clock clock;

    public DecideClosureService(Cases cases, TriagedAlerts alerts, CaseRecord record, CaseworkEvents events,
                                CollectRepeatsService collection, Clock clock) {
        this.cases = cases;
        this.alerts = alerts;
        this.record = record;
        this.events = events;
        this.collection = collection;
        this.clock = clock;
    }

    @Transactional
    public AmlCase approve(CaseId id, int reviewedVersion, StaffId supervisor) {
        AmlCase waiting = forChange(id);
        return store(waiting.approveClosure(reviewedVersion, undecided(waiting), now(supervisor)), Optional.empty());
    }

    @Transactional
    public AmlCase sendBack(CaseId id, int reviewedVersion, ReturnReason reason, JustificationNote note,
                            StaffId supervisor) {
        List<MatchGroupingKey> matches = collection.lockMatchesOf(id);
        AmlCase returned = store(forChange(id).returnToReview(reviewedVersion, reason, now(supervisor)),
                Optional.of(note));
        collection.collectInto(returned, matches);
        return forChange(id);
    }

    private UndecidedAlerts undecided(AmlCase waiting) {
        Page<TriagedAlert> queued = alerts.undecidedOfHolderOf(waiting.account(), LISTED);
        return new UndecidedAlerts(queued.items().stream().map(TriagedAlert::id).toList(), queued.totalItems());
    }

    private AmlCase forChange(CaseId id) {
        return cases.findForChange(id).orElseThrow(() -> CaseRefusedException.noCase(id));
    }

    private AmlCase store(CaseChange change, Optional<JustificationNote> note) {
        record.add(change, note);
        events.changed(change);
        return change.after();
    }

    private StaffAction now(StaffId supervisor) {
        return new StaffAction(supervisor, clock.instant());
    }
}
