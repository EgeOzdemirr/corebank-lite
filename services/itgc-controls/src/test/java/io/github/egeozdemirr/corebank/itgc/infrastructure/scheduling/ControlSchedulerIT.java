package io.github.egeozdemirr.corebank.itgc.infrastructure.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import io.github.egeozdemirr.corebank.itgc.application.ControlRunSummary;
import io.github.egeozdemirr.corebank.itgc.application.ControlRuns;
import io.github.egeozdemirr.corebank.itgc.application.ItgcControl;
import io.github.egeozdemirr.corebank.itgc.application.LoginRecords;
import io.github.egeozdemirr.corebank.itgc.application.PeopleDirectory;
import io.github.egeozdemirr.corebank.itgc.application.UserDirectory;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.itgc.support.TestRuns;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.List;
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

    @Autowired
    private ControlScheduler scheduler;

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
        assertThat(sodRuns().getFirst().outcome()).isEqualTo(ControlOutcome.EFFECTIVE);

        jdbc.sql("UPDATE shedlock SET lock_until = now() AT TIME ZONE 'utc' + INTERVAL '1 hour'").update();
        scheduler.runLocked(sodControl());
        assertThat(sodRuns()).hasSize(recorded);

        jdbc.sql("UPDATE shedlock SET lock_until = now() AT TIME ZONE 'utc' - INTERVAL '1 hour'").update();
        given(directory.accounts()).willThrow(new SourceUnavailableException(UnavailableReason.NO_ANSWER));
        scheduler.runLocked(sodControl());
        assertThat(sodRuns()).hasSize(recorded + 1);
        assertThat(sodRuns().getFirst().unavailableReason()).isEqualTo(UnavailableReason.NO_ANSWER);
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

    private long finished(String outcome) {
        return meters.get("corebank.jobs.run").tags("task", "itgc-ar-01", "outcome", outcome).timer().count();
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
