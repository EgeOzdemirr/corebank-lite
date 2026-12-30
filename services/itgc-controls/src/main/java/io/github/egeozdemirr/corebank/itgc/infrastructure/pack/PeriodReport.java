package io.github.egeozdemirr.corebank.itgc.infrastructure.pack;

import io.github.egeozdemirr.corebank.evidence.PackFile;
import io.github.egeozdemirr.corebank.evidence.PdfReport;
import io.github.egeozdemirr.corebank.itgc.application.ControlOverview;
import io.github.egeozdemirr.corebank.itgc.application.ControlRunSummary;
import io.github.egeozdemirr.corebank.itgc.application.FindingState;
import io.github.egeozdemirr.corebank.itgc.application.PeriodEvidence;
import io.github.egeozdemirr.corebank.itgc.application.TrackedFinding;
import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.Continuity;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.Pause;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * The pack's report for a person to read: which period, what each control concluded and whether it ran throughout. The
 * tables beside it hold the same facts for a program.
 */
final class PeriodReport {

    private static final List<String> GUIDE = List.of(
            "controls.csv: every control in operation and how regularly it ran.",
            "runs.csv: every run of the period, also those without a verdict. A run whose unavailable_reason is"
                    + " NOTHING_TO_TEST read its source and found nothing in the period to test; with any other reason"
                    + " the source, or a test, gave no answer. verdict_on_empty_population marks a run that said"
                    + " EFFECTIVE although it had tested nothing; it stays as it was recorded and proves nothing.",
            "populations.csv: the latest concluded run of each control: the digest of its whole population and the"
                    + " seed of its sample.",
            "findings.csv: every finding of the period, numbered, from when it was found to when it was resolved.",
            "access-decisions.csv: the access reviews of the period, account by account.",
            PeopleFile.PATH + ": whom or what the findings are about, the samples and evidence of the latest concluded"
                    + " runs, and the access reviews with logins, roles and reasons. It opens with this pack's own key"
                    + " only, which auditors are given and which is destroyed when its retention period ends.");
    private static final List<String> LIMITS = List.of(
            "The populations themselves: only their digests are kept, so an auditor who draws a sample again reads the"
                    + " source.",
            "The samples and evidence of earlier runs: they stay in the service's record.");

    private PeriodReport() {
    }

    static PackFile of(PeriodEvidence evidence) {
        AuditPeriod period = evidence.overview().period();
        PdfReport report = new PdfReport().heading("IT general controls: evidence of the audit period")
                .fact("Pack", evidence.packId())
                .fact("Period", period.startsAt() + " to " + evidence.createdAt())
                .fact("Period version", period.version())
                .fact("Why it starts then", period.rationale())
                .fact("Made by", evidence.createdBy());
        report.heading("Files");
        GUIDE.forEach(report::line);
        report.heading("Not in this pack");
        LIMITS.forEach(report::line);
        evidence.overview().controls().forEach(line ->
                addControl(report, line, evidence.overview().expectedInterval(), evidence.findings()));
        report.heading("Access reviews");
        evidence.accessReviews().forEach(review -> addReview(report, review));
        if (evidence.accessReviews().isEmpty()) {
            report.line("No review was opened in the period.");
        }
        return report.as("report.pdf", evidence.createdAt());
    }

    private static void addControl(PdfReport report, ControlOverview.Line line, Duration interval,
                                   List<TrackedFinding> findings) {
        ControlId id = line.control().definition().id();
        report.heading(id + ": " + line.control().title())
                .fact("Judged by", line.control().definition().basis())
                .fact("Latest outcome", line.latestRun().map(PeriodReport::describe)
                        .orElse("the control has never run"));
        line.continuity().ifPresent(continuity -> addContinuity(report, continuity, interval));
        report.fact("Findings", "%d open, %d accepted, %d resolved, %d from before the period".formatted(
                count(findings, id, FindingState.OPEN), count(findings, id, FindingState.RISK_ACCEPTED),
                count(findings, id, FindingState.RESOLVED),
                findings.stream().filter(finding -> finding.control().equals(id) && finding.beforePeriod()).count()));
        longestToResolve(findings, id).ifPresent(longest -> report.fact("Longest to resolve", longest));
    }

    private static String describe(ControlRunSummary run) {
        String meaning = switch (run.conclusion()) {
            case VERDICT -> "";
            case VERDICT_ON_NOTHING -> " (verdict given on an empty population)";
            case NOTHING_TO_TEST -> " (no verdict: the source was read and held nothing to test)";
            case NO_ANSWER -> " (no verdict: " + run.unavailableReason() + ")";
        };
        return run.outcome() + meaning + " at " + run.finishedAt();
    }

    private static void addContinuity(PdfReport report, Continuity continuity, Duration interval) {
        report.fact("Expected", "a run every " + interval)
                .fact("Runs", "%d since %s, %d without a verdict, %d missed".formatted(continuity.runs(),
                        continuity.observedFrom(), continuity.runsWithoutVerdict(), continuity.missedRuns()))
                .fact("With nothing to test", "%d of those without a verdict".formatted(
                        continuity.runsWithNothingToTest()))
                .fact("Verdicts given on an empty population", continuity.verdictsOnNothing())
                .fact("Longest pause", describe(continuity.longestPause()))
                .fact("Without a verdict", describe(continuity.longestWithoutVerdict()));
    }

    private static String describe(Pause pause) {
        return "%s, from %s to %s".formatted(pause.length(), pause.from(), pause.to());
    }

    /** Findings from before the period are counted apart, as the runs count them (ADR-0033). */
    private static long count(List<TrackedFinding> findings, ControlId control, FindingState state) {
        return findings.stream().filter(finding -> finding.control().equals(control) && !finding.beforePeriod()
                && finding.state() == state).count();
    }

    private static Optional<Duration> longestToResolve(List<TrackedFinding> findings, ControlId control) {
        return findings.stream().filter(finding -> finding.control().equals(control) && !finding.beforePeriod()
                        && finding.resolvedAt() != null)
                .map(finding -> Duration.between(finding.firstFoundAt(), finding.resolvedAt()))
                .max(Duration::compareTo);
    }

    private static void addReview(PdfReport report, AccessReview review) {
        report.line("%s, opened %s: %s, %d of %d accounts decided".formatted(review.id(), review.openedAt(),
                review.status(), review.decisions().size(), review.accounts().size()));
    }
}
