package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.util.List;
import java.util.Objects;

/**
 * Screens a name against every entry of the lists in force (ADR-0031): normalised, compared with each of an entry's
 * names, and every entry with a name that reaches the threshold is a match. Listed names are normalised once, when
 * screening is set up. The matches come in the lists' order, so the same name always gives the same matches.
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
