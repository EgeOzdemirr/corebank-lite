package io.github.egeozdemirr.corebank.itgc.support;

import io.github.egeozdemirr.corebank.itgc.application.ControlOverview;
import io.github.egeozdemirr.corebank.itgc.application.ControlRunSummary;
import io.github.egeozdemirr.corebank.itgc.application.ControlSummary;
import io.github.egeozdemirr.corebank.itgc.application.FindingState;
import io.github.egeozdemirr.corebank.itgc.application.PeriodEvidence;
import io.github.egeozdemirr.corebank.itgc.application.RunCounts;
import io.github.egeozdemirr.corebank.itgc.application.TrackedFinding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Continuity;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Pause;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidenceKey;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewVerdict;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The evidence of a period for tests: a control that ran with a pause, one that never ran, an open and a resolved
 * finding, and an access review with one decision.
 */
public final class TestPeriods {

    public static final EvidenceKey KEY = new EvidenceKey("0f".repeat(32));
    public static final String CREATED_BY = "a1000000-0000-4000-8000-000000000012";
    public static final Instant CREATED_AT = Instant.parse("2026-12-26T06:00:00Z");
    /** As a service account's finding names it: the login is in the subject's id too. */
    public static final String LOGIN_IN_ID = "declared:KEYCLOAK:useradmin1";
    public static final String LOGIN_IN_MATTER = "granted by useradmin2";
    private static final Duration INTERVAL = Duration.ofHours(6);
    private static final int RUNS = 5;
    private static final long MISSED = 3;

    private TestPeriods() {
    }

    public static PeriodEvidence evidence() {
        ControlRun run = TestRuns.concluded(TestRuns.SOD, TestRuns.FINISHED_AT, TestRuns.conflict(1));
        ControlRunSummary summary = new ControlRunSummary(run.id(), run.control(), TestRuns.PERIOD,
                ControlOutcome.NOT_EFFECTIVE, null, new RunCounts(3, 1, 0), RunCounts.NONE, run.startedAt(),
                run.finishedAt());
        Pause pause = new Pause(TestRuns.FINISHED_AT, TestRuns.FINISHED_AT.plus(INTERVAL.multipliedBy(MISSED + 1)));
        ControlOverview overview = new ControlOverview(TestRuns.PERIOD, INTERVAL, List.of(
                new ControlOverview.Line(new ControlSummary(run.control(), "Roles are held apart"),
                        Optional.of(summary),
                        Optional.of(new Continuity(run.startedAt(), RUNS, 2, 1, 1, MISSED, pause, pause))),
                new ControlOverview.Line(new ControlSummary(new ControlDefinition(new ControlId("ITGC-ZZ-01"), 1,
                        "a basis"), "Never run"), Optional.empty(), Optional.empty())));
        return new PeriodEvidence(UUID.randomUUID(), CREATED_BY, CREATED_AT, overview, List.of(summary),
                List.of(open(TestRuns.conflict(1)), resolved()), List.of(run), List.of(review()));
    }

    /** A period in which these runs are all there is, each the latest of a control of its own. */
    public static PeriodEvidence evidenceOf(ControlRun... runs) {
        List<ControlRunSummary> summaries = Stream.of(runs).map(TestPeriods::summaryOf).toList();
        ControlOverview overview = new ControlOverview(TestRuns.PERIOD, INTERVAL, summaries.stream()
                .map(run -> new ControlOverview.Line(new ControlSummary(run.control(), "A control for tests"),
                        Optional.of(run), Optional.empty())).toList());
        return new PeriodEvidence(UUID.randomUUID(), CREATED_BY, CREATED_AT, overview, summaries, List.of(),
                List.of(), List.of());
    }

    private static ControlRunSummary summaryOf(ControlRun run) {
        return new ControlRunSummary(run.id(), run.control(), TestRuns.PERIOD, run.outcome(),
                run.result().unavailableReason().orElse(null), new RunCounts(run.result().testedItems(), 0, 0),
                RunCounts.NONE, run.startedAt(), run.finishedAt());
    }

    private static TrackedFinding open(Finding finding) {
        return new TrackedFinding(TestRuns.SOD, finding, FindingState.OPEN, false, null, TestRuns.FINISHED_AT,
                TestRuns.FINISHED_AT, null);
    }

    private static TrackedFinding resolved() {
        return new TrackedFinding(TestRuns.SOD, new Finding("CONFLICTING_ROLES",
                new Subject(LOGIN_IN_ID, "useradmin1"), LOGIN_IN_MATTER), FindingState.RESOLVED, false, null,
                TestRuns.FINISHED_AT, TestRuns.FINISHED_AT, TestRuns.FINISHED_AT.plus(INTERVAL));
    }

    private static AccessReview review() {
        return TestReviews.decided(TestReviews.opened(TestReviews.NOW),
                TestReviews.decision(TestReviews.APPROVER, ReviewVerdict.KEEP, TestReviews.REVIEWER));
    }
}
