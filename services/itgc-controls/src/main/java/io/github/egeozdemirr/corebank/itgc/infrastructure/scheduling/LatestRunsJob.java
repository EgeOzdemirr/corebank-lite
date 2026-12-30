package io.github.egeozdemirr.corebank.itgc.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.itgc.application.ControlRunQueryService;
import io.github.egeozdemirr.corebank.itgc.application.ControlRunSummary;
import io.github.egeozdemirr.corebank.itgc.application.ItgcControl;
import io.github.egeozdemirr.corebank.itgc.domain.control.Conclusion;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditTrailState;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.MultiGauge.Row;
import io.micrometer.core.instrument.Tags;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Shows how every control's latest run ended and when, and what ITGC-OPS-02 last said about the audit trail's chain
 * and index, for the dashboard (ADR-0018, ADR-0033). A control has a series for each outcome, one of them 1; all are 0
 * for a control that never ran, whose time is not a number, so that nothing to show differs from a query that finds
 * nothing. A run that had nothing to test has a series of its own, apart from a source nobody could read. The
 * numbers come from the database: a restart changes nothing, and every instance has the same and needs no lock. A
 * reading that fails takes the gauges away instead of leaving old ones.
 */
@Component
class LatestRunsJob {

    static final String JOB = "itgc-latest-runs";
    static final String OUTCOME_METER = "corebank.itgc.latest.outcome";
    static final String FINISHED_METER = "corebank.itgc.latest.run.timestamp";
    static final String AUDIT_TRAIL_METER = "corebank.itgc.audit.trail.outcome";
    static final String CONTROL_TAG = "control";
    static final String OUTCOME_TAG = "outcome";
    static final String PART_TAG = "part";
    static final String CHAIN = "chain";
    static final String INDEX = "index";
    static final String NOTHING_TO_TEST = UnavailableReason.NOTHING_TO_TEST.name();
    private static final List<String> VERDICTS = Stream.of(ControlOutcome.values()).map(Enum::name).toList();
    private static final List<String> ALL_SHOWN =
            Stream.concat(VERDICTS.stream(), Stream.of(NOTHING_TO_TEST)).toList();

    private final List<ControlId> controls;
    private final ControlRunQueryService runs;
    private final ScheduledJobMetrics jobMetrics;
    private final MultiGauge outcomes;
    private final MultiGauge finished;
    private final MultiGauge auditTrail;

    LatestRunsJob(List<ItgcControl> controls, ControlRunQueryService runs, ScheduledJobMetrics jobMetrics,
                  MeterRegistry meters) {
        this.controls = controls.stream().map(control -> control.definition().id()).toList();
        this.runs = runs;
        this.jobMetrics = jobMetrics;
        this.outcomes = MultiGauge.builder(OUTCOME_METER)
                .description("1 for the outcome of the control's latest run, 0 for the others")
                .register(meters);
        this.finished = MultiGauge.builder(FINISHED_METER)
                .description("When the control's latest run ended, as seconds since 1970; not a number if it never ran")
                .baseUnit("seconds")
                .register(meters);
        this.auditTrail = MultiGauge.builder(AUDIT_TRAIL_METER)
                .description("1 for what ITGC-OPS-02 last said about this part of the audit trail, 0 for the others")
                .register(meters);
        jobMetrics.requireMonitored(JOB);
    }

    @Scheduled(fixedDelayString = "${corebank.itgc.latest-runs.interval}",
            initialDelayString = "${corebank.itgc.latest-runs.initial-delay}")
    void run() {
        jobMetrics.run(JOB, this::read);
    }

    private void read() {
        List<LatestRun> latest = List.of();
        List<Row<?>> trail = List.of();
        try {
            latest = controls.stream().map(control -> new LatestRun(control, runs.latestOf(control))).toList();
            trail = trailRows(runs.auditTrail());
        } finally {
            outcomes.register(latest.stream().flatMap(LatestRunsJob::outcomeRows).toList(), true);
            finished.register(latest.stream().<Row<?>>map(LatestRunsJob::finishedRow).toList(), true);
            auditTrail.register(trail, true);
        }
    }

    private static Stream<Row<?>> outcomeRows(LatestRun latest) {
        return rows(CONTROL_TAG, latest.control().value(), ALL_SHOWN, latest.run().map(LatestRunsJob::shownOutcome));
    }

    private static String shownOutcome(ControlRunSummary run) {
        return run.conclusion() == Conclusion.NOTHING_TO_TEST ? NOTHING_TO_TEST : run.outcome().name();
    }

    private static Row<?> finishedRow(LatestRun latest) {
        Number finishedAt = latest.run().<Number>map(run -> run.finishedAt().getEpochSecond()).orElse(Double.NaN);
        return Row.of(Tags.of(CONTROL_TAG, latest.control().value()), finishedAt);
    }

    private static List<Row<?>> trailRows(Optional<AuditTrailState> trail) {
        return Stream.concat(partRows(CHAIN, trail.map(AuditTrailState::chain)),
                partRows(INDEX, trail.map(AuditTrailState::index))).toList();
    }

    private static Stream<Row<?>> partRows(String part, Optional<ControlOutcome> latest) {
        return rows(PART_TAG, part, VERDICTS, latest.map(ControlOutcome::name));
    }

    private static Stream<Row<?>> rows(String tag, String value, List<String> outcomes, Optional<String> latest) {
        return outcomes.stream().map(outcome -> Row.of(Tags.of(tag, value, OUTCOME_TAG, outcome),
                latest.filter(outcome::equals).isPresent() ? 1 : 0));
    }

    private record LatestRun(ControlId control, Optional<ControlRunSummary> run) {
    }
}
