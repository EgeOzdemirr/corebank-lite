package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertedParties;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * The draft of a suspicious transaction report (ADR-0032): what a case that ended in {@link
 * ClosureOutcome#STR_DRAFTED} concluded, with the alerts it rests on. It is put together from the case record and never
 * stored on its own: from the proposal on, only repeats of a match the case already examines join it. The report is
 * simulated and is sent nowhere.
 */
public record ReportDraft(AmlCase reported, List<ReportedAlert> alerts) {

    /** Every form of the draft says so itself. */
    public static final String NOTICE = "SIMULATED DRAFT - sent to no authority";

    public ReportDraft {
        Objects.requireNonNull(reported, "reported");
        alerts = List.copyOf(alerts);
        if (reported.proposal().filter(made -> made.outcome() == ClosureOutcome.STR_DRAFTED).isEmpty()) {
            throw CaseRefusedException.noReportDrafted();
        }
        if (alerts.isEmpty()) {
            throw new IllegalArgumentException("a case examines at least one alert");
        }
    }

    public ClosureProposal conclusion() {
        return reported.proposal().orElseThrow();
    }

    /** When the first of the reported activity happened. */
    public Instant activityFrom() {
        return windows().map(DetectionWindow::from).min(Comparator.naturalOrder()).orElseThrow();
    }

    public Instant activityUntil() {
        return windows().map(DetectionWindow::until).max(Comparator.naturalOrder()).orElseThrow();
    }

    private Stream<DetectionWindow> windows() {
        return alerts.stream().map(reportedAlert -> reportedAlert.alert().alert().window());
    }

    /** An alert of the case with the parties of its transfers. */
    public record ReportedAlert(TriagedAlert alert, List<AlertedParties> parties) {

        public ReportedAlert {
            Objects.requireNonNull(alert, "alert");
            parties = List.copyOf(parties);
        }
    }
}
