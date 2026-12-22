package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.SuppressedMatch;
import java.util.List;
import java.util.Optional;

/** A match after the whitelist was asked about it: raised as an alert or, if an approval covers it, suppressed. */
record ScreenedMatch(SanctionsAlert alert, Optional<SuppressedMatch> suppression) {

    List<SanctionsAlert> raised() {
        return suppression.isPresent() ? List.of() : List.of(alert);
    }

    List<SuppressedMatch> suppressed() {
        return suppression.stream().toList();
    }
}
