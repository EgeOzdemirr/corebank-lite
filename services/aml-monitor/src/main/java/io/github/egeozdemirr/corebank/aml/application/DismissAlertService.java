package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.Dismissal;
import io.github.egeozdemirr.corebank.aml.domain.casework.DismissalReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.NoteSubject;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriageRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.staff.ActorId;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * One analyst dismisses an alert with a reason and a note (ADR-0032, K10). Whether the dismissal is reviewed by a
 * supervisor is drawn here and is not told to the analyst.
 */
@Service
public class DismissAlertService {

    private final TriagedAlerts alerts;
    private final Dismissals dismissals;
    private final CheckNoteService noteCheck;
    private final ReviewSample sample;
    private final CaseworkEvents events;
    private final Clock clock;

    public DismissAlertService(TriagedAlerts alerts, Dismissals dismissals, CheckNoteService noteCheck,
                               ReviewSample sample, CaseworkEvents events, Clock clock) {
        this.alerts = alerts;
        this.dismissals = dismissals;
        this.noteCheck = noteCheck;
        this.sample = sample;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public Dismissal dismiss(AlertId id, DismissalReason reason, JustificationNote note, StaffId analyst) {
        TriagedAlert alert = alerts.findForChange(id).orElseThrow(() -> TriageRefusedException.noAlert(id));
        StaffAction action = new StaffAction(analyst, clock.instant());
        Dismissal dismissal = alert.dismiss(reason, action, sample.drawNext());
        noteCheck.requireNoPartyOf(new NoteSubject.OfAlert(id, dismissal.account()), note, ActorId.of(analyst),
                action.at());
        dismissals.add(dismissal, note);
        events.decided(dismissal);
        return dismissal;
    }
}
