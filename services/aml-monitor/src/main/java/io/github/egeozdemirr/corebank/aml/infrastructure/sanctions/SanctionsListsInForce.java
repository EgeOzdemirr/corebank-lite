package io.github.egeozdemirr.corebank.aml.infrastructure.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListInForce;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersion;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The version of each list this instance screens against, with its entries: the one loaded from its configured file
 * at start-up (ADR-0031).
 */
public record SanctionsListsInForce(Map<SanctionsSource, ListInForce> lists) {

    public SanctionsListsInForce {
        lists = Map.copyOf(Objects.requireNonNull(lists, "lists"));
    }

    public static SanctionsListsInForce of(List<ListInForce> loaded) {
        return new SanctionsListsInForce(loaded.stream()
                .collect(Collectors.toUnmodifiableMap(inForce -> inForce.version().source(), Function.identity())));
    }

    public SanctionsListVersion of(SanctionsSource source) {
        return lists.get(source).version();
    }

    /** Every list in force, in the sources' order, so that screening compares entries in the same order each time. */
    public List<ListInForce> inOrder() {
        return lists.values().stream().sorted(Comparator.comparing(inForce -> inForce.version().source())).toList();
    }
}
