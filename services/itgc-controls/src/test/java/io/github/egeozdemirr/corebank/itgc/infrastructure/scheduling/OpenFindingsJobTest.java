package io.github.egeozdemirr.corebank.itgc.infrastructure.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import io.github.egeozdemirr.corebank.itgc.application.ControlRunQueryService;
import io.github.egeozdemirr.corebank.itgc.application.ControlRuns;
import io.github.egeozdemirr.corebank.itgc.application.FindingState;
import io.github.egeozdemirr.corebank.itgc.application.ItgcControl;
import io.github.egeozdemirr.corebank.itgc.application.TrackedFinding;
import io.github.egeozdemirr.corebank.itgc.domain.acceptance.RiskAcceptances;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.support.TestRuns;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMonitoringProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OpenFindingsJobTest {

    private static final ControlId CHANGES = new ControlId("ITGC-CM-01");

    private final MeterRegistry meters = new SimpleMeterRegistry();
    private final ControlRuns runs = mock(ControlRuns.class);
    private final OpenFindingsJob job = new OpenFindingsJob(List.of(control(TestRuns.SOD), control(CHANGES)),
            new ControlRunQueryService(runs, new RiskAcceptances(1, List.of()), Clock.systemUTC()),
            new ScheduledJobMetrics(meters, Clock.systemUTC(), new ScheduledJobMonitoringProperties(
                    Map.of(OpenFindingsJob.JOB, Duration.ofMinutes(30)))), meters);

    /** Resolved and earlier findings call nobody, accepted ones count apart; a control without any says zero. */
    @Test
    void openAndAcceptedFindingsOfThePeriodCount_eachForItself() {
        given(runs.trackedFindings(anySet())).willReturn(List.of(
                finding(TestRuns.SOD, 1, FindingState.OPEN, false), finding(TestRuns.SOD, 2, FindingState.OPEN, false),
                finding(TestRuns.SOD, 3, FindingState.RESOLVED, false),
                finding(CHANGES, 1, FindingState.RISK_ACCEPTED, false),
                finding(CHANGES, 2, FindingState.OPEN, true)));

        job.run();

        assertThat(openFindings(TestRuns.SOD)).isEqualTo(2);
        assertThat(openFindings(CHANGES)).isZero();
        assertThat(findings(OpenFindingsJob.ACCEPTED_METER, TestRuns.SOD)).isZero();
        assertThat(findings(OpenFindingsJob.ACCEPTED_METER, CHANGES)).isOne();
    }

    /** Zero would say that nothing is open; the job's own alarms report the failure. */
    @Test
    void aCountThatFails_leavesNoOldNumbers() {
        given(runs.trackedFindings(anySet())).willReturn(List.of())
                .willThrow(new IllegalStateException("no database"));
        job.run();

        assertThatThrownBy(job::run).isInstanceOf(IllegalStateException.class);

        assertThat(meters.find(OpenFindingsJob.METER).gauges()).isEmpty();
        assertThat(meters.find(OpenFindingsJob.ACCEPTED_METER).gauges()).isEmpty();
    }

    private long openFindings(ControlId control) {
        return findings(OpenFindingsJob.METER, control);
    }

    private long findings(String meter, ControlId control) {
        return Math.round(meters.get(meter).tag(OpenFindingsJob.CONTROL_TAG, control.value())
                .gauge().value());
    }

    private static TrackedFinding finding(ControlId control, int account, FindingState state, boolean beforePeriod) {
        return new TrackedFinding(control, TestRuns.conflict(account), state, beforePeriod, null,
                TestRuns.FINISHED_AT, TestRuns.FINISHED_AT, null);
    }

    private static ItgcControl control(ControlId id) {
        ItgcControl control = mock(ItgcControl.class);
        given(control.definition()).willReturn(new ControlDefinition(id, 1, "a definition for tests"));
        return control;
    }
}
