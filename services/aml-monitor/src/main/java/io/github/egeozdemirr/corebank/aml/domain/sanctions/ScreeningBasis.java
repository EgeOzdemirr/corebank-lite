package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.alert.NameBasedUuid;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * What names are screened with: R05's version in force and the version of every list in force, as one id (ADR-0031).
 * Another list version or another threshold is another basis, and every holder is screened again with it.
 */
public record ScreeningBasis(UUID value) {

    public ScreeningBasis {
        Objects.requireNonNull(value, "value");
    }

    /** The same rule version and list versions, in the sources' order, always give the same basis. */
    public static ScreeningBasis of(RuleDefinition rule, List<ListInForce> lists) {
        String versions = lists.stream().map(inForce -> "list=" + inForce.version().versionId() + "\n")
                .collect(Collectors.joining());
        return new ScreeningBasis(NameBasedUuid.of("screening\nrule=" + rule.reference() + "\nparameters="
                + rule.digest().hex() + "\n" + versions));
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
