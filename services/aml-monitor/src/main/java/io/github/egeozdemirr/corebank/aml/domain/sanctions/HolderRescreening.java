package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Compares an account holder with the lists in force again (ADR-0031, K7). A match says something new only if no alert
 * on this account and entry was raised while the list described the entry as it does now. An analyst has that alert, or
 * has decided about it, a whitelisted match included. An entry that is new, or described differently, is an alert,
 * whatever was decided about it before.
 */
public final class HolderRescreening {

    private final PartyScreening screening;
    private final ListedEntries listedEntries;
    private final ScreeningBasis basis;

    public HolderRescreening(PartyScreening screening, ListedEntries listedEntries, ScreeningBasis basis) {
        this.screening = Objects.requireNonNull(screening, "screening");
        this.listedEntries = Objects.requireNonNull(listedEntries, "listedEntries");
        this.basis = Objects.requireNonNull(basis, "basis");
    }

    public ScreeningBasis basis() {
        return basis;
    }

    /**
     * @param alertedAs how the listed entry of a match was described for each alert raised on that match so far
     * @param at        when the holder is screened again, which is when a new match came to be
     */
    public Result screen(AccountHolder holder, Function<MatchGroupingKey, Collection<ListEntryDigest>> alertedAs,
                         Instant at) {
        Map<Boolean, List<SanctionsAlert>> byKnown = screening.screen(holder.screenedAt(at)).stream()
                .collect(Collectors.partitioningBy(alert -> isKnown(alert.groupingKey(), alertedAs)));
        return new Result(byKnown.get(false), byKnown.get(true).size());
    }

    private boolean isKnown(MatchGroupingKey match,
                            Function<MatchGroupingKey, Collection<ListEntryDigest>> alertedAs) {
        return alertedAs.apply(match).stream().anyMatch(digest -> listedEntries.isStillAs(match, digest));
    }

    /** The matches to alert on, and how many others were known already. */
    public record Result(List<SanctionsAlert> newMatches, int knownMatches) {

        public Result {
            newMatches = List.copyOf(newMatches);
        }
    }
}
