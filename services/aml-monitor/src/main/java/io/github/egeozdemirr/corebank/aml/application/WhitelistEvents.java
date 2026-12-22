package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.whitelist.NoteReveal;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;

/** Announces what happens to the whitelist, in the transaction of the change (ADR-0007). Never the note. */
public interface WhitelistEvents {

    void changed(WhitelistEntry entry);

    void noteRevealed(NoteReveal reveal);
}
