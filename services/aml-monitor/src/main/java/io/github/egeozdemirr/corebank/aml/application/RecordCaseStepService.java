package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseChange;
import io.github.egeozdemirr.corebank.aml.domain.casework.NoteSubject;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records what somebody of the staff did with a case and announces it: the only way a case gets a note. */
@Service
public class RecordCaseStepService {

    private final CaseRecord record;
    private final CheckNoteService noteCheck;
    private final CaseworkEvents events;

    public RecordCaseStepService(CaseRecord record, CheckNoteService noteCheck, CaseworkEvents events) {
        this.record = record;
        this.noteCheck = noteCheck;
        this.events = events;
    }

    @Transactional
    public AmlCase record(CaseChange change) {
        return store(change, Optional.empty());
    }

    @Transactional
    public AmlCase record(CaseChange change, JustificationNote note) {
        noteCheck.requireNoPartyOf(new NoteSubject.OfCase(change.after().id(), change.after().account()), note,
                change.step().actor(), change.step().at());
        return store(change, Optional.of(note));
    }

    private AmlCase store(CaseChange change, Optional<JustificationNote> note) {
        record.add(change, note);
        events.changed(change);
        return change.after();
    }
}
