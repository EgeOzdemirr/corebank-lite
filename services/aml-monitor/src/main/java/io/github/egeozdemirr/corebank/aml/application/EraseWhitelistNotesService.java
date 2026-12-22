package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistRules;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Erases the notes of whitelist entries that ended longer ago than notes are kept (ADR-0030); the decisions stay. */
@Service
public class EraseWhitelistNotesService {

    private final WhitelistNotes notes;
    private final WhitelistRules rules;
    private final Clock clock;

    public EraseWhitelistNotesService(WhitelistNotes notes, WhitelistRules rules, Clock clock) {
        this.notes = notes;
        this.rules = rules;
        this.clock = clock;
    }

    /** @return how many notes were erased */
    @Transactional
    public int eraseDue(int batchSize) {
        Instant now = clock.instant();
        return notes.erase(rules.notesDueForEntriesEndedBy(now), now, batchSize);
    }
}
