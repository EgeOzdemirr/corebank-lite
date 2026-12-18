package io.github.egeozdemirr.corebank.aml.infrastructure.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersion;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The version of each list this instance screens against: the one loaded from its configured file at start-up. */
public record SanctionsListsInForce(Map<SanctionsSource, SanctionsListVersion> versions) {

    public SanctionsListsInForce {
        versions = Map.copyOf(Objects.requireNonNull(versions, "versions"));
    }

    public static SanctionsListsInForce of(List<SanctionsListVersion> loaded) {
        return new SanctionsListsInForce(loaded.stream()
                .collect(Collectors.toUnmodifiableMap(SanctionsListVersion::source, Function.identity())));
    }

    public SanctionsListVersion of(SanctionsSource source) {
        return versions.get(source);
    }
}
