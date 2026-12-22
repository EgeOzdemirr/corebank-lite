package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import java.util.Objects;

/** An R05 alert and the listed entry it matched, which the alert keeps as its evidence (ADR-0031). */
public record SanctionsAlert(Alert alert, SanctionsMatch match) {

    public SanctionsAlert {
        Objects.requireNonNull(alert, "alert");
        Objects.requireNonNull(match, "match");
    }

    /** The same for every alert on this account and listed entry. */
    public MatchGroupingKey groupingKey() {
        return new MatchGroupingKey(alert.accountId(), match.source(), match.entry());
    }
}
