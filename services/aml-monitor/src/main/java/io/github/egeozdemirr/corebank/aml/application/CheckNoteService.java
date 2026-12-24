package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.NoteSubject;
import io.github.egeozdemirr.corebank.aml.domain.casework.PartyNameRefusal;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.staff.ActorId;
import io.github.egeozdemirr.corebank.aml.domain.staff.InvalidNoteException;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.PartyNameCheck;
import java.time.Instant;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Refuses a note that names a party of the alert or case it is written about, before it is stored (ADR-0034), and
 * records the refusal: it tells the writer that the name is right.
 */
@Service
public class CheckNoteService {

    private final PartyNames names;
    private final PartyNameCheck check;
    private final RecordPartyNameRefusalService refusals;

    public CheckNoteService(PartyNames names, PartyNameCheck check, RecordPartyNameRefusalService refusals) {
        this.names = names;
        this.check = check;
        this.refusals = refusals;
    }

    void requireNoPartyOf(NoteSubject subject, JustificationNote note, ActorId writer, Instant at) {
        if (check.findsOneOf(partiesOf(subject), note)) {
            refusals.record(new PartyNameRefusal(subject, writer, at));
            throw InvalidNoteException.partyName();
        }
    }

    private Set<PartyName> partiesOf(NoteSubject subject) {
        return switch (subject) {
            case NoteSubject.OfAlert about -> names.ofPartiesOf(about.alert());
            case NoteSubject.OfCase about -> names.ofPartiesOf(about.caseId());
        };
    }
}
