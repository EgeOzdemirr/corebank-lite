package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.PartyNameCheck;
import org.springframework.stereotype.Service;

/** Refuses a note that names a party of the alert or case it is written about, before it is stored (ADR-0034). */
@Service
public class CheckNoteService {

    private final PartyNames names;
    private final PartyNameCheck check;

    public CheckNoteService(PartyNames names, PartyNameCheck check) {
        this.names = names;
        this.check = check;
    }

    void requireNoPartyOf(AlertId alert, JustificationNote note) {
        check.requireNoneIn(note, names.ofPartiesOf(alert));
    }

    void requireNoPartyOf(CaseId examined, JustificationNote note) {
        check.requireNoneIn(note, names.ofPartiesOf(examined));
    }
}
