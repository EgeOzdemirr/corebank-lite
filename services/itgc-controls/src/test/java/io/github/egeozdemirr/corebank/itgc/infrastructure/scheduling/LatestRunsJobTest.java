package io.github.egeozdemirr.corebank.itgc.infrastructure.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import io.github.egeozdemirr.corebank.itgc.application.ControlRunQueryService;
import io.github.egeozdemirr.corebank.itgc.application.ControlRunSummary;
import io.github.egeozdemirr.corebank.itgc.application.ItgcControl;
import io.github.egeozdemirr.corebank.itgc.application.RunCounts;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditTrailState;
import io.github.egeozdemirr.corebank.itgc.support.TestRuns;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMonitoringProperties;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LatestRunsJobTest {

    private static final ControlId NEVER_RAN = new ControlId("ITGC-CM-01");

    private final MeterRegistry meters = new SimpleMeterRegistry();
    private final ControlRunQueryService runs = mock(ControlRunQueryService.class);
    private final LatestRunsJob job = new LatestRunsJob(List.of(control(TestRuns.SOD), control(NEVER_RAN)), runs,
            new ScheduledJobMetrics(meters, Clock.systemUTC(), new ScheduledJobMonitoringProperties(
                    Map.of(LatestRunsJob.JOB, Duration.ofMinutes(10)))), meters);

    @BeforeEach
    void nothingRanYet() {
        given(runs.latestOf(TestRuns.SOD)).willReturn(Optional.empty());
        given(runs.latestOf(NEVER_RAN)).willReturn(Optional.empty());
        given(runs.auditTrail()).willReturn(Optional.empty());
    }

    @Test
    void theLatestOutcomeIsOne_andTheOthersAreZero() {
        given(runs.latestOf(TestRuns.SOD)).willReturn(Optional.of(run(ControlOutcome.NOT_EFFECTIVE)),
                Optional.of(run(ControlOutcome.SOURCE_UNAVAILABLE)));

        job.run();
        assertThat(outcome(TestRuns.SOD, ControlOutcome.NOT_EFFECTIVE)).isOne();
        assertThat(outcome(TestRuns.SOD, ControlOutcome.EFFECTIVE)).isZero();
        assertThat(outcome(TestRuns.SOD, ControlOutcome.SOURCE_UNAVAILABLE)).isZero();
        assertThat(Math.round(finishedAt(TestRuns.SOD).value())).isEqualTo(TestRuns.FINISHED_AT.getEpochSecond());

        job.run();
        assertThat(outcome(TestRuns.SOD, ControlOutcome.NOT_EFFECTIVE)).isZero();
        assertThat(outcome(TestRuns.SOD, ControlOutcome.SOURCE_UNAVAILABLE)).isOne();
    }

    /** Nothing to test and no source are two things to somebody who looks at the dashboard. */
    @Test
    void aRunWithNothingToTest_isNoMissingSource() {
        given(runs.latestOf(TestRuns.SOD)).willReturn(Optional.of(run(ControlOutcome.SOURCE_UNAVAILABLE,
                UnavailableReason.NOTHING_TO_TEST)));

        job.run();

        assertThat(outcome(TestRuns.SOD, LatestRunsJob.NOTHING_TO_TEST)).isOne();
        assertThat(outcome(TestRuns.SOD, ControlOutcome.SOURCE_UNAVAILABLE)).isZero();
        assertThat(outcome(NEVER_RAN, LatestRunsJob.NOTHING_TO_TEST)).isZero();
    }

    /** Its series exist, so a dashboard that finds none has a wrong query. */
    @Test
    void aControlThatNeverRan_hasNoOutcomeAndNoTime() {
        job.run();

        for (ControlOutcome outcome : ControlOutcome.values()) {
            assertThat(outcome(NEVER_RAN, outcome)).isZero();
            assertThat(auditTrail(LatestRunsJob.CHAIN, outcome)).isZero();
        }
        assertThat(finishedAt(NEVER_RAN).value()).isNaN();
    }

    @Test
    void theChainAndTheIndexOfTheAuditTrail_areShownEachForItself() {
        given(runs.auditTrail()).willReturn(Optional.of(
                new AuditTrailState(ControlOutcome.EFFECTIVE, ControlOutcome.NOT_EFFECTIVE)));

        job.run();

        assertThat(auditTrail(LatestRunsJob.CHAIN, ControlOutcome.EFFECTIVE)).isOne();
        assertThat(auditTrail(LatestRunsJob.CHAIN, ControlOutcome.NOT_EFFECTIVE)).isZero();
        assertThat(auditTrail(LatestRunsJob.INDEX, ControlOutcome.EFFECTIVE)).isZero();
        assertThat(auditTrail(LatestRunsJob.INDEX, ControlOutcome.NOT_EFFECTIVE)).isOne();
    }

    /** An old outcome would look like today's; the job's own alarms report the failure. */
    @Test
    void aReadingThatFails_leavesNothingOld() {
        job.run();
        given(runs.latestOf(TestRuns.SOD)).willThrow(new IllegalStateException("no database"));

        assertThatThrownBy(job::run).isInstanceOf(IllegalStateException.class);

        assertThat(meters.find(LatestRunsJob.OUTCOME_METER).gauges()).isEmpty();
        assertThat(meters.find(LatestRunsJob.FINISHED_METER).gauges()).isEmpty();
        assertThat(meters.find(LatestRunsJob.AUDIT_TRAIL_METER).gauges()).isEmpty();
    }

    private long outcome(ControlId control, ControlOutcome outcome) {
        return outcome(control, outcome.name());
    }

    private long outcome(ControlId control, String outcome) {
        return Math.round(meters.get(LatestRunsJob.OUTCOME_METER).tags(LatestRunsJob.CONTROL_TAG, control.value(),
                LatestRunsJob.OUTCOME_TAG, outcome).gauge().value());
    }

    private long auditTrail(String part, ControlOutcome outcome) {
        return Math.round(meters.get(LatestRunsJob.AUDIT_TRAIL_METER).tags(LatestRunsJob.PART_TAG, part,
                LatestRunsJob.OUTCOME_TAG, outcome.name()).gauge().value());
    }

    private Gauge finishedAt(ControlId control) {
        return meters.get(LatestRunsJob.FINISHED_METER).tag(LatestRunsJob.CONTROL_TAG, control.value()).gauge();
    }

    private static ControlRunSummary run(ControlOutcome outcome) {
        return run(outcome, null);
    }

    private static ControlRunSummary run(ControlOutcome outcome, UnavailableReason reason) {
        return new ControlRunSummary(UUID.randomUUID(), definition(TestRuns.SOD), TestRuns.PERIOD, outcome, reason,
                new RunCounts(1, 0, 0), new RunCounts(0, 0, 0), TestRuns.FINISHED_AT, TestRuns.FINISHED_AT);
    }

    private static ItgcControl control(ControlId id) {
        ItgcControl control = mock(ItgcControl.class);
        given(control.definition()).willReturn(definition(id));
        return control;
    }

    private static ControlDefinition definition(ControlId id) {
        return new ControlDefinition(id, 1, "a definition for tests");
    }
}
