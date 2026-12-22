package io.github.egeozdemirr.corebank.aml.api;

import java.util.UUID;

/** An opened note. It never appears in {@link #toString()}. */
public record WhitelistNoteResponse(UUID whitelistEntryId, String note) {

    @Override
    public String toString() {
        return "WhitelistNoteResponse[whitelistEntryId=" + whitelistEntryId + "]";
    }
}
