package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** What the lists in force say about each entry now, as digests (ADR-0031). */
public final class ListedEntries {

    private final Map<ListedEntry, ListEntryDigest> digests;

    public ListedEntries(List<ListInForce> lists) {
        this.digests = Objects.requireNonNull(lists, "lists").stream()
                .flatMap(inForce -> inForce.list().entries().stream()
                        .map(entry -> Map.entry(new ListedEntry(inForce.version().source(), entry.entryId()),
                                ListEntryDigest.of(entry))))
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** False if the match's entry left its list or is described differently from what the digest stands for. */
    public boolean isStillAs(MatchGroupingKey match, ListEntryDigest examined) {
        return examined.equals(digests.get(new ListedEntry(match.source(), match.entry())));
    }

    private record ListedEntry(SanctionsSource source, ListEntryId entry) {
    }
}
