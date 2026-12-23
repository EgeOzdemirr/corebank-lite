package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.DataReveal;
import io.github.egeozdemirr.corebank.aml.domain.casework.RevealSubject;
import io.github.egeozdemirr.corebank.aml.domain.casework.StepNote;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriageRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertedParties;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyDetails;
import io.github.egeozdemirr.corebank.aml.domain.staff.DataReader;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Opens notes and parties in full for a stated reason (ADR-0030, ADR-0032). A case's are opened by its assigned
 * analyst or by someone who oversees cases. Every opening is announced in the same transaction, so nobody reads
 * without the audit trail learning who did and why.
 */
@Service
public class RevealCaseDataService {

    private final Cases cases;
    private final TriagedAlerts alerts;
    private final AlertedPartyReader parties;
    private final CaseworkNotes notes;
    private final CaseworkEvents events;
    private final Clock clock;

    public RevealCaseDataService(Cases cases, TriagedAlerts alerts, AlertedPartyReader parties, CaseworkNotes notes,
                                 CaseworkEvents events, Clock clock) {
        this.cases = cases;
        this.alerts = alerts;
        this.parties = parties;
        this.notes = notes;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public PartyDetails revealParties(CaseId id, TransferId transfer, RevealReason reason, DataReader reader) {
        AmlCase examined = openableCase(id, reader);
        AlertedParties found = parties.inCase(id, transfer)
                .orElseThrow(CaseRefusedException::transferNotExamined);
        PartyDetails kept = found.parties().orElseThrow(() -> CaseRefusedException.noParties(found.state()));
        announce(examined.account(), new RevealSubject.CaseTransferParties(id, transfer), reason, reader.staff());
        return kept;
    }

    @Transactional
    public List<StepNote> revealCaseNotes(CaseId id, RevealReason reason, DataReader reader) {
        reader.requireOwnReason(reason);
        AmlCase examined = openableCase(id, reader);
        List<StepNote> written = notes.ofCase(id);
        announce(examined.account(), new RevealSubject.CaseNotes(id, examined.version()), reason, reader.staff());
        return written;
    }

    /** A dismissal has no assignee: whoever may read dismissed alerts may open its note, as for the whitelist's. */
    @Transactional
    public JustificationNote revealDismissalNote(AlertId alert, RevealReason reason, DataReader reader) {
        reader.requireOwnReason(reason);
        TriagedAlert dismissed = alerts.find(alert).orElseThrow(() -> TriageRefusedException.noAlert(alert));
        JustificationNote note = notes.ofDismissal(alert)
                .orElseThrow(() -> TriageRefusedException.noDismissal(alert));
        announce(dismissed.alert().accountId(), new RevealSubject.DismissalNote(alert), reason, reader.staff());
        return note;
    }

    private AmlCase openableCase(CaseId id, DataReader reader) {
        AmlCase found = cases.find(id).orElseThrow(() -> CaseRefusedException.noCase(id));
        found.requireOpenableBy(reader);
        return found;
    }

    private void announce(AccountId account, RevealSubject subject, RevealReason reason, StaffId reader) {
        events.revealed(new DataReveal(account, subject, reason, new StaffAction(reader, clock.instant())));
    }
}
