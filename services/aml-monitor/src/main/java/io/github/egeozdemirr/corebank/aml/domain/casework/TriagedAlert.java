package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsMatch;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import java.util.Objects;
import java.util.Optional;

/**
 * A stored alert with what became of it (ADR-0032). An alert is dismissed or put into one case, never both, and a
 * dismissal a supervisor overturned leaves only the case. A sanctions alert is never dismissed by one person, because
 * declaring its match false takes two people everywhere else (the whitelist, ADR-0031).
 *
 * @param customer whose account it is on; empty until the account's opening has arrived
 */
public record TriagedAlert(Alert alert, Optional<CustomerId> customer, Optional<SanctionsMatch> match,
                           Optional<Dismissal> dismissal,
                           Optional<CaseId> inCase) {

    public TriagedAlert {
        Objects.requireNonNull(alert, "alert");
        Objects.requireNonNull(customer, "customer");
        Objects.requireNonNull(match, "match");
        Objects.requireNonNull(dismissal, "dismissal");
        Objects.requireNonNull(inCase, "inCase");
    }

    public AlertStatus status() {
        if (inCase.isPresent()) {
            return AlertStatus.IN_CASE;
        }
        return dismissal.filter(given -> !given.isOverturned()).isPresent() ? AlertStatus.DISMISSED : AlertStatus.NEW;
    }

    public AlertId id() {
        return alert.alertId();
    }

    /** The account and listed entry a sanctions alert is about; its repeats share it. */
    public Optional<MatchGroupingKey> groupingKey() {
        return match.map(matched -> new SanctionsAlert(alert, matched).groupingKey());
    }

    public Dismissal dismiss(DismissalReason reason, StaffAction by, boolean sampled) {
        requireNew();
        if (match.isPresent()) {
            throw TriageRefusedException.sanctionsAlertNeedsCase();
        }
        if (dismissal.isPresent()) {
            throw TriageRefusedException.overturnedNeedsCase();
        }
        return new Dismissal(id(), alert.accountId(), reason, by, sampled, Optional.empty());
    }

    /** Dismissed alerts and alerts in a case stay where they are. */
    public void requireNew() {
        AlertStatus status = status();
        if (status == AlertStatus.IN_CASE) {
            throw TriageRefusedException.alreadyInCase();
        }
        if (status == AlertStatus.DISMISSED) {
            throw TriageRefusedException.alreadyDismissed();
        }
    }
}
