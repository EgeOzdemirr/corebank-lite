package io.github.egeozdemirr.corebank.aml.infrastructure.outbox;

import io.github.egeozdemirr.corebank.aml.domain.casework.RevealSubject;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePart;

/** The kinds of protected data somebody can open, as the metrics name them. */
enum RevealedData {
    CASE_NOTES,
    DISMISSAL_NOTE,
    WHITELIST_NOTE,
    TRANSFER_PARTIES,
    /** The key of the encrypted notes in a case's evidence pack. */
    EVIDENCE_NOTES_KEY,
    /** The key of the encrypted parties in a case's evidence pack. */
    EVIDENCE_PARTIES_KEY;

    static RevealedData of(RevealSubject subject) {
        return switch (subject) {
            case RevealSubject.CaseTransferParties parties -> TRANSFER_PARTIES;
            case RevealSubject.CaseNotes notes -> CASE_NOTES;
            case RevealSubject.DismissalNote note -> DISMISSAL_NOTE;
        };
    }

    static RevealedData keyOf(EvidencePart part) {
        return switch (part) {
            case NOTES -> EVIDENCE_NOTES_KEY;
            case PARTIES -> EVIDENCE_PARTIES_KEY;
        };
    }
}
