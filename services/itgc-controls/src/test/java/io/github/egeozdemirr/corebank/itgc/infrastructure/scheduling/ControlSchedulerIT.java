package io.github.egeozdemirr.corebank.itgc.infrastructure.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import io.github.egeozdemirr.corebank.itgc.application.ChangeHistory;
import io.github.egeozdemirr.corebank.itgc.application.ControlRunSummary;
import io.github.egeozdemirr.corebank.itgc.application.ControlRuns;
import io.github.egeozdemirr.corebank.itgc.application.ItgcControl;
import io.github.egeozdemirr.corebank.itgc.application.LoginRecords;
import io.github.egeozdemirr.corebank.itgc.application.PeopleDirectory;
import io.github.egeozdemirr.corebank.itgc.application.UserDirectory;
import io.github.egeozdemirr.corebank.itgc.domain.change.BranchProtection;
import io.github.egeozdemirr.corebank.itgc.domain.change.BranchRule;
import io.github.egeozdemirr.corebank.itgc.domain.change.ChangePolicy;
import io.github.egeozdemirr.corebank.itgc.domain.change.RequiredCheck;
import io.github.egeozdemirr.corebank.itgc.domain.control.Conclusion;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.itgc.support.TestRuns;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.config.IntervalTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** The jobs of the controls: one per control, under its lock, and a missing source counts as a failed run. */
@SpringBootTest
@Import(PostgresContainerConfiguration.class)
class ControlSchedulerIT {

    private static final String SOD_JOB = "itgc-sod-01";

    @Autowired
    private ControlScheduler scheduler;

    @Autowired
    private OpenFindingsJob openFindings;

    @Autowired
    private LatestRunsJob latestRuns;

    @Autowired
    private List<ItgcControl> controls;

    @Autowired
    private ControlRuns runs;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private MeterRegistry meters;

    @MockitoBean
    private UserDirectory directory;

    @MockitoBean
    private PeopleDirectory people;

    @MockitoBean
    private LoginRecords logins;

    @MockitoBean
    private ChangeHistory history;

    @Autowired
    private ChangePolicy policy;

    @Test
    void everyControlHasAJobOfItsOwn() {
        ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();

        scheduler.configureTasks(registrar);

        assertThat(registrar.getFixedDelayTaskList()).hasSameSizeAs(controls)
                .allSatisfy(task -> assertThat(task).isInstanceOf(IntervalTask.class));
    }

    @Test
    void aRunIsRecorded_andSkippedWhileAnotherInstanceHoldsTheLock() {
        given(directory.accounts()).willReturn(List.of());
        scheduler.runLocked(sodControl());
        int recorded = sodRuns().size();
        assertThat(sodRuns().getFirst().unavailableReason()).isEqualTo(UnavailableReason.NOTHING_TO_TEST);

        jdbc.sql("UPDATE shedlock SET lock_until = now() AT TIME ZONE 'utc' + INTERVAL '1 hour'").update();
        scheduler.runLocked(sodControl());
        assertThat(sodRuns()).hasSize(recorded);

        jdbc.sql("UPDATE shedlock SET lock_until = now() AT TIME ZONE 'utc' - INTERVAL '1 hour'").update();
        given(directory.accounts()).willThrow(new SourceUnavailableException(UnavailableReason.NO_ANSWER));
        scheduler.runLocked(sodControl());
        assertThat(sodRuns()).hasSize(recorded + 1);
        assertThat(sodRuns().getFirst().unavailableReason()).isEqualTo(UnavailableReason.NO_ANSWER);
    }

    /** A source with nothing in it is no fault: the job succeeded, so neither CorebankJobFailing nor -Stale rings. */
    @Test
    void aControlWithNothingToTest_isNoAlarm() {
        given(directory.accounts()).willReturn(List.of());
        jdbc.sql("UPDATE shedlock SET lock_until = now() AT TIME ZONE 'utc' - INTERVAL '1 hour'").update();
        long succeeded = finished(SOD_JOB, "success");
        long failed = finished(SOD_JOB, "failure");

        scheduler.runLocked(sodControl());

        assertThat(finished(SOD_JOB, "success")).isEqualTo(succeeded + 1);
        assertThat(finished(SOD_JOB, "failure")).isEqualTo(failed);
        assertThat(sodRuns().getFirst().conclusion()).isEqualTo(Conclusion.NOTHING_TO_TEST);
    }

    /** Only time cures a record that is too short; an alarm for it would ring for weeks and be switched off. */
    @Test
    void aTestWithoutAnAnswer_failsTheJobUnlessOnlyTimeCanHelp() {
        given(people.people()).willReturn(List.of());
        ItgcControl access = control(new ControlId("ITGC-AR-01"));

        given(logins.observedSince()).willReturn(Instant.now());
        scheduler.runLocked(access);
        assertThat(finished("success")).isOne();
        assertThat(finished("failure")).isZero();

        jdbc.sql("UPDATE shedlock SET lock_until = now() AT TIME ZONE 'utc' - INTERVAL '1 hour'").update();
        given(logins.observedSince()).willThrow(new SourceUnavailableException(UnavailableReason.NOT_RECORDED));
        scheduler.runLocked(access);
        assertThat(finished("failure")).isOne();
        assertThat(runs.latest(access.definition().id(), 2)).extracting(ControlRunSummary::outcome)
                .containsOnly(ControlOutcome.SOURCE_UNAVAILABLE);
    }

    /**
     * Who may bypass the branch's rules stays unseen for good, which is no alarm; a missing or expired token is one,
     * because somebody can replace it.
     */
    @Test
    void whatNobodyCanChange_isNoAlarm_andAMissingTokenIsOne() {
        ItgcControl changes = control(new ControlId("ITGC-CM-01"));
        given(history.changes()).willReturn(List.of());
        given(history.protection()).willReturn(asDeclared());

        scheduler.runLocked(changes);
        assertThat(finished("itgc-cm-01", "success")).isOne();
        assertThat(finished("itgc-cm-01", "failure")).isZero();

        jdbc.sql("UPDATE shedlock SET lock_until = now() AT TIME ZONE 'utc' - INTERVAL '1 hour'").update();
        given(history.changes()).willThrow(new SourceUnavailableException(UnavailableReason.NO_TOKEN));
        scheduler.runLocked(changes);
        assertThat(finished("itgc-cm-01", "failure")).isOne();

        assertThat(runs.latest(changes.definition().id(), 2)).extracting(ControlRunSummary::unavailableReason)
                .containsExactly(UnavailableReason.NO_TOKEN, UnavailableReason.NEEDS_WRITE_ACCESS);
        assertThat(meters.get("corebank.itgc.source.token.expiry").tag("source", "github").gauge().value()).isNaN();
    }

    /** The alarm CorebankItgcControlNotEffective reads one series per control, also for one that never ran. */
    @Test
    void everyControlShowsHowManyFindingsAreOpen() {
        openFindings.run();

        assertThat(meters.get(OpenFindingsJob.METER).gauges()).hasSameSizeAs(controls);
        assertThat(meters.get(OpenFindingsJob.ACCEPTED_METER).gauges()).hasSameSizeAs(controls);
    }

    /** As the database has it, so a restart does not forget it; the dashboard finds a series for every control. */
    @Test
    void theLatestRunOfEveryControlIsShown() {
        given(directory.accounts()).willReturn(List.of());
        jdbc.sql("UPDATE shedlock SET lock_until = now() AT TIME ZONE 'utc' - INTERVAL '1 hour'").update();
        scheduler.runLocked(sodControl());

        latestRuns.run();

        assertThat(meters.get(LatestRunsJob.OUTCOME_METER).tag("control", TestRuns.SOD.value())
                .tag("outcome", LatestRunsJob.NOTHING_TO_TEST).gauge().value()).isOne();
        assertThat(Math.round(meters.get(LatestRunsJob.FINISHED_METER).tag("control", TestRuns.SOD.value()).gauge()
                .value())).isEqualTo(sodRuns().getFirst().finishedAt().getEpochSecond());
        assertThat(meters.get(LatestRunsJob.OUTCOME_METER).gauges())
                .hasSize(controls.size() * (ControlOutcome.values().length + 1));
        assertThat(meters.get(LatestRunsJob.AUDIT_TRAIL_METER).gauges()).hasSize(2 * ControlOutcome.values().length);
    }

    private BranchProtection asDeclared() {
        return new BranchProtection(
                policy.branchRules().stream().map(rule -> new BranchRule(rule, Map.of())).toList(),
                policy.requiredChecks().stream().map(RequiredCheck::name).collect(Collectors.toSet()));
    }

    private long finished(String outcome) {
        return finished("itgc-ar-01", outcome);
    }

    private long finished(String task, String outcome) {
        return meters.get("corebank.jobs.run").tags("task", task, "outcome", outcome).timer().count();
    }

    private ItgcControl sodControl() {
        return control(TestRuns.SOD);
    }

    private ItgcControl control(ControlId id) {
        return controls.stream().filter(control -> control.definition().id().equals(id)).findFirst().orElseThrow();
    }

    private List<ControlRunSummary> sodRuns() {
        return runs.latest(TestRuns.SOD, 100);
    }
}
