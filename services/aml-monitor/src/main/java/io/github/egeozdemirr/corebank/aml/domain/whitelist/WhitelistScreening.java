package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedEntries;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import java.util.Objects;
import java.util.Optional;

/**
 * Whether an approved whitelist entry covers a match (ADR-0031). It does if the event occurred while the approval
 * applied and the list in force still describes the listed entry as it was when the decision was made. Anything else
 * is an alert: the decision was about another time or another description.
 */
public final class WhitelistScreening {

    private final ListedEntries listedEntries;

    public WhitelistScreening(ListedEntries listedEntries) {
        this.listedEntries = Objects.requireNonNull(listedEntries, "listedEntries");
    }

    /** The match as suppressed, or nothing if it must raise its alert. */
    public Optional<SuppressedMatch> suppress(SanctionsAlert alert, Optional<WhitelistApproval> approval) {
        return approval.filter(candidate -> candidate.appliesAt(alert.alert().detectedAt()))
                .filter(candidate -> listedEntries.isStillAs(alert.groupingKey(), candidate.listedEntry()))
                .map(covering -> new SuppressedMatch(alert, covering));
    }
}
