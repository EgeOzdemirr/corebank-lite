package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.Objects;

/**
 * Something a run keeps for its report besides sample and findings, such as each privileged account with its owner. The
 * kind groups the lines of one report table.
 */
public record EvidenceLine(String kind, ExaminedItem item) {

    public EvidenceLine {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(item, "item");
    }
}
