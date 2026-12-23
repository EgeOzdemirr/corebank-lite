package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Screens a name against every entry of the lists in force (ADR-0031): normalised, compared with each of an entry's
 * names, and the entry whose name is most alike is the match if it reaches the threshold. Listed names are normalised
 * once, when screening is set up. Of entries equally alike, the first in the lists' order is the match, so the same
 * name always gives the same match.
 */
public final class SanctionsScreening {

    private final NameNormaliser normaliser;
    private final NameMatcher matcher;
    private final List<ScreenedEntry> entries;

    public SanctionsScreening(NameNormaliser normaliser, NameMatcher matcher, List<ListInForce> lists) {
        this.normaliser = Objects.requireNonNull(normaliser, "normaliser");
        this.matcher = Objects.requireNonNull(matcher, "matcher");
        this.entries = Objects.requireNonNull(lists, "lists").stream()
                .flatMap(inForce -> inForce.list().entries().stream()
                        .map(entry -> new ScreenedEntry(inForce.version(), entry.entryId(),
                                entry.names().stream().map(name -> normaliser.normalise(name.value())).toList())))
                .toList();
    }

    /** The entry the name matches best, if any reaches the threshold. */
    public Optional<SanctionsMatch> bestMatch(String name, MatchThreshold threshold) {
        return matches(name, threshold).stream()
                .reduce((best, next) -> next.similarity().value().compareTo(best.similarity().value()) > 0
                        ? next : best);
    }

    /** Every entry the name reaches the threshold against, in the lists' order. */
    public List<SanctionsMatch> matches(String name, MatchThreshold threshold) {
        NormalisedName normalised = normaliser.normalise(name);
        return entries.stream()
                .map(entry -> new SanctionsMatch(entry.version().source(), entry.version().versionId(), entry.entryId(),
                        entry.similarityTo(normalised, matcher)))
                .filter(match -> match.similarity().reaches(threshold))
                .toList();
    }

    private record ScreenedEntry(SanctionsListVersion version, ListEntryId entryId, List<NormalisedName> names) {

        Similarity similarityTo(NormalisedName name, NameMatcher matcher) {
            return names.stream().map(listed -> matcher.similarity(name, listed)).max(Similarity.ORDER)
                    .orElse(Similarity.NONE);
        }
    }
}
