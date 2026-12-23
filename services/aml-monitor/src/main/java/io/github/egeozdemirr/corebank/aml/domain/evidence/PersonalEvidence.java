package io.github.egeozdemirr.corebank.aml.domain.evidence;

import io.github.egeozdemirr.corebank.aml.domain.casework.StepNote;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertedParties;
import java.util.List;

/**
 * What in a case's evidence may describe a person (ADR-0034): the notes of its steps, and the names and IBANs of the
 * transfers it examines, or why a transfer has none. A pack holds it encrypted only.
 */
public record PersonalEvidence(List<StepNote> notes, List<AlertedParties> parties) {

    public PersonalEvidence {
        notes = List.copyOf(notes);
        parties = List.copyOf(parties);
    }

    boolean hasNoteOf(int step) {
        return notes.stream().anyMatch(note -> note.step() == step);
    }
}
