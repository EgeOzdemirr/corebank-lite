package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.whitelist.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import java.time.Instant;
import java.util.Optional;

/** The analysts' notes (ADR-0030): encrypted, opened only with a recorded reason, erased when their time is up. */
public interface WhitelistNotes {

    /** Empty once the note has been erased. */
    Optional<JustificationNote> findNote(WhitelistEntryId id);

    /** @return how many notes were erased, at most {@code limit}, of entries that ended by {@code endedBy} */
    int erase(Instant endedBy, Instant erasedAt, int limit);
}
