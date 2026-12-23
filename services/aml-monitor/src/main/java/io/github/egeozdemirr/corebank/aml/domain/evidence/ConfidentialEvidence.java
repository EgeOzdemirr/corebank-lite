package io.github.egeozdemirr.corebank.aml.domain.evidence;

import io.github.egeozdemirr.corebank.aml.domain.casework.StepNote;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertedParties;
import java.util.List;

/**
 * What of a case's evidence not everybody who holds a pack may read (ADR-0034): the notes of its steps, and the names
 * and IBANs of the transfers it examines, or why a transfer has none. A pack holds both encrypted only.
 */
public record ConfidentialEvidence(List<StepNote> notes, List<AlertedParties> parties) {

    public ConfidentialEvidence {
        notes = List.copyOf(notes);
        parties = List.copyOf(parties);
    }

    boolean hasNoteOf(int step) {
        return notes.stream().anyMatch(note -> note.step() == step);
    }
}
