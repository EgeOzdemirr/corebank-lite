package io.github.egeozdemirr.corebank.itgc.infrastructure.pack;

import io.github.egeozdemirr.corebank.evidence.CsvTable;
import io.github.egeozdemirr.corebank.evidence.PackFile;
import io.github.egeozdemirr.corebank.itgc.application.ControlOverview;
import io.github.egeozdemirr.corebank.itgc.application.ControlRunSummary;
import io.github.egeozdemirr.corebank.itgc.application.PeriodEvidence;
import io.github.egeozdemirr.corebank.itgc.application.TrackedFinding;
import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.Conclusion;
import io.github.egeozdemirr.corebank.itgc.domain.control.Continuity;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.Concluded;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessDecision;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewedAccount;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The readable tables of a pack. They hold ids this system gave out, codes, counts and times, and never what a finding
 * is about: that is in {@link PeopleFile}, under the same finding number, run id or account id.
 */
final class PeriodTables {

    private static final String CONTROL_ID = "control_id";
    private static final String NOTHING = "";

    private PeriodTables() {
    }

    static List<PackFile> of(PeriodEvidence evidence) {
        return List.of(controls(evidence.overview()), runs(evidence.runs()),
                populations(evidence.latestConcluded()), findings(evidence.findings()),
                accessDecisions(evidence.accessReviews()));
    }

    private static PackFile controls(ControlOverview overview) {
        CsvTable table = new CsvTable(CONTROL_ID, "title", "control_version", "judged_by",
                "expected_interval_seconds", "observed_from", "runs", "runs_without_verdict",
                "runs_with_nothing_to_test", "verdicts_on_empty_population", "missed_runs",
                "longest_pause_seconds", "longest_pause_from", "longest_pause_to",
                "longest_without_verdict_seconds", "latest_run_id", "latest_outcome",
                "latest_unavailable_reason", "latest_verdict_on_empty_population");
        for (ControlOverview.Line line : overview.controls()) {
            ControlDefinition control = line.control().definition();
            table.row(control.id(), line.control().title(), control.version(), control.basis(),
                    overview.expectedInterval().toSeconds(),
                    orNothing(line.continuity().map(Continuity::observedFrom)),
                    orNothing(line.continuity().map(Continuity::runs)),
                    orNothing(line.continuity().map(Continuity::runsWithoutVerdict)),
                    orNothing(line.continuity().map(Continuity::runsWithNothingToTest)),
                    orNothing(line.continuity().map(Continuity::verdictsOnNothing)),
                    orNothing(line.continuity().map(Continuity::missedRuns)),
                    orNothing(line.continuity().map(continuity -> continuity.longestPause().length().toSeconds())),
                    orNothing(line.continuity().map(continuity -> continuity.longestPause().from())),
                    orNothing(line.continuity().map(continuity -> continuity.longestPause().to())),
                    orNothing(line.continuity().map(continuity ->
                            continuity.longestWithoutVerdict().length().toSeconds())),
                    orNothing(line.latestRun().map(ControlRunSummary::id)),
                    orNothing(line.latestRun().map(ControlRunSummary::outcome)),
                    orNothing(line.latestRun().map(ControlRunSummary::unavailableReason)),
                    orNothing(line.latestRun().map(PeriodTables::isVerdictOnNothing)));
        }
        return table.as("controls.csv");
    }

    private static PackFile runs(List<ControlRunSummary> runs) {
        CsvTable table = new CsvTable("run_id", CONTROL_ID, "control_version", "judged_by",
                "audit_period_version", "started_at", "finished_at", "outcome", "unavailable_reason",
                "verdict_on_empty_population", "population", "findings", "accepted_findings",
                "population_before_period", "findings_before_period", "accepted_findings_before_period");
        for (ControlRunSummary run : runs) {
            table.row(run.id(), run.control().id(), run.control().version(), run.control().basis(),
                    orNothing(Optional.ofNullable(run.period()).map(AuditPeriod::version)), run.startedAt(),
                    run.finishedAt(), run.outcome(), Objects.requireNonNullElse(run.unavailableReason(), NOTHING),
                    isVerdictOnNothing(run),
                    run.counts().population(), run.counts().findings(), run.counts().acceptedFindings(),
                    run.beforePeriod().population(), run.beforePeriod().findings(),
                    run.beforePeriod().acceptedFindings());
        }
        return table.as("runs.csv");
    }

    /** What proves each control's latest tested population, and the seed that draws its sample again. */
    private static PackFile populations(List<ControlRun> runs) {
        CsvTable table = new CsvTable("run_id", CONTROL_ID, "finished_at", "population_size", "population_sha256",
                "sample_seed", "sample_size", "tests_without_answer");
        for (ControlRun run : runs) {
            Concluded concluded = (Concluded) run.result();
            table.row(run.id(), run.control().id(), run.finishedAt(), concluded.populationSize(),
                    concluded.populationSha256(), concluded.sample().seed(), concluded.sample().items().size(),
                    concluded.unavailableTests().stream().map(test -> test.test() + ":" + test.reason())
                            .collect(Collectors.joining(" ")));
        }
        return table.as("populations.csv");
    }

    private static PackFile findings(List<TrackedFinding> findings) {
        CsvTable table = new CsvTable("finding", CONTROL_ID, "code", "state", "risk_acceptance", "before_period",
                "first_found_at", "last_found_at", "resolved_at", "seconds_to_resolve");
        int number = 0;
        for (TrackedFinding tracked : findings) {
            number++;
            Optional<TrackedFinding> resolved = Optional.of(tracked).filter(finding -> finding.resolvedAt() != null);
            table.row(number, tracked.control(), tracked.finding().code(), tracked.state(),
                    Objects.requireNonNullElse(tracked.riskAcceptanceId(), NOTHING), tracked.beforePeriod(),
                    tracked.firstFoundAt(), tracked.lastFoundAt(), orNothing(resolved.map(TrackedFinding::resolvedAt)),
                    orNothing(resolved.map(finding -> Duration.between(finding.firstFoundAt(), finding.resolvedAt())
                            .toSeconds())));
        }
        return table.as("findings.csv");
    }

    /** One line per account, decided or not. */
    private static PackFile accessDecisions(List<AccessReview> reviews) {
        CsvTable table = new CsvTable("review_id", "opened_at", "opened_by", "review_status", "account_id", "verdict",
                "decided_by", "decided_at");
        for (AccessReview review : reviews) {
            for (ReviewedAccount account : review.accounts()) {
                Optional<AccessDecision> decision = review.decisionOn(account.id());
                table.row(review.id(), review.openedAt(), review.openedBy(), review.status(), account.id(),
                        orNothing(decision.map(AccessDecision::verdict)),
                        orNothing(decision.map(AccessDecision::decidedBy)),
                        orNothing(decision.map(AccessDecision::decidedAt)));
            }
        }
        return table.as("access-decisions.csv");
    }

    private static boolean isVerdictOnNothing(ControlRunSummary run) {
        return run.conclusion() == Conclusion.VERDICT_ON_NOTHING;
    }

    private static Object orNothing(Optional<?> value) {
        return value.isPresent() ? value.get() : NOTHING;
    }
}
