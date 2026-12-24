package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.whitelist.NoteReveal;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import java.time.Instant;

/** Announces what happens to the whitelist, in the transaction of the change (ADR-0007). Never the note. */
public interface WhitelistEvents {

    void changed(WhitelistEntry entry);

    /** Announces the entry's state again, unchanged, because what was published of it is not that state. */
    void restated(WhitelistEntry entry, Instant at);

    void noteRevealed(NoteReveal reveal);
}
