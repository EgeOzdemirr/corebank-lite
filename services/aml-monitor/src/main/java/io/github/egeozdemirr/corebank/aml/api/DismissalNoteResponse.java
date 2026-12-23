package io.github.egeozdemirr.corebank.aml.api;

import java.util.UUID;

/** The note of a dismissal, only as the answer to a recorded opening. */
public record DismissalNoteResponse(UUID alertId, String note) {
}
