package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import java.util.Objects;

/** That someone opened a whitelist entry's note, and why; never the note. */
public record NoteReveal(WhitelistEntryId entry, MatchGroupingKey match, RevealReason reason, StaffAction opened) {

    public NoteReveal {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(match, "match");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(opened, "opened");
    }
}
