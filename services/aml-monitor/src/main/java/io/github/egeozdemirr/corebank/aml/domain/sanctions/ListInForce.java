package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.util.Objects;

/** A list version screening uses, with the entries read from its file (ADR-0031). */
public record ListInForce(SanctionsListVersion version, SanctionsList list) {

    public ListInForce {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(list, "list");
        if (version.source() != list.source() || version.entryCount() != list.entries().size()) {
            throw new IllegalArgumentException("A list version and its entries belong together");
        }
    }
}
