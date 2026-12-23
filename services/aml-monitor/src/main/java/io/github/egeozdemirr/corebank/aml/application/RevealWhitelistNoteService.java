package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.staff.DataReader;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.NoteReveal;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistNotFoundException;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Opens a whitelist entry's note for a stated reason (ADR-0030). The opening is announced in the same transaction, so
 * nobody reads a note without the audit trail learning who did and why.
 */
@Service
public class RevealWhitelistNoteService {

    private final WhitelistEntries entries;
    private final WhitelistNotes notes;
    private final WhitelistEvents events;
    private final Clock clock;

    public RevealWhitelistNoteService(WhitelistEntries entries, WhitelistNotes notes, WhitelistEvents events,
                                      Clock clock) {
        this.entries = entries;
        this.notes = notes;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public JustificationNote reveal(WhitelistEntryId id, RevealReason reason, DataReader reader) {
        reader.requireOwnReason(reason);
        WhitelistEntry entry = entries.find(id).orElseThrow(() -> WhitelistNotFoundException.entry(id));
        JustificationNote note = notes.findNote(id).orElseThrow(() -> WhitelistNotFoundException.note(id));
        events.noteRevealed(new NoteReveal(id, entry.subject().match(), reason,
                new StaffAction(reader.staff(), clock.instant())));
        return note;
    }
}
