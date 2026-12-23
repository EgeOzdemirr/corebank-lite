package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.application.CaseworkNotes.StepNote;
import java.util.List;
import java.util.UUID;

/** The notes of a case's steps, only as the answer to a recorded opening. */
public record CaseNotesResponse(UUID caseId, List<StepNoteResponse> notes) {

    public CaseNotesResponse {
        notes = List.copyOf(notes);
    }

    static CaseNotesResponse from(UUID caseId, List<StepNote> written) {
        return new CaseNotesResponse(caseId, written.stream()
                .map(note -> new StepNoteResponse(note.step(), note.note().value())).toList());
    }

    /** A note and the number of its step in the case file. */
    public record StepNoteResponse(int step, String note) {
    }
}
