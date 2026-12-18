package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/** One person or organisation on a list, with its names: the primary name first, then its aliases, without repeats. */
public record SanctionsListEntry(ListEntryId entryId, PartyType partyType, List<ListedName> names) {

    public SanctionsListEntry {
        Objects.requireNonNull(entryId, "entryId");
        Objects.requireNonNull(partyType, "partyType");
        Objects.requireNonNull(names, "names");
        names = List.copyOf(new LinkedHashSet<>(names));
        if (names.isEmpty()) {
            throw new InvalidSanctionsListException("Entry " + entryId + " has no name");
        }
    }

    public ListedName primaryName() {
        return names.getFirst();
    }
}
