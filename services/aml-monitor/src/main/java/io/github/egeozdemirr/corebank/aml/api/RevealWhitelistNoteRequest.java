package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.whitelist.NoteRevealReason;
import jakarta.validation.constraints.NotNull;

/** Why the note is opened; recorded in the audit trail. */
public record RevealWhitelistNoteRequest(@NotNull NoteRevealReason reasonCode) {
}
