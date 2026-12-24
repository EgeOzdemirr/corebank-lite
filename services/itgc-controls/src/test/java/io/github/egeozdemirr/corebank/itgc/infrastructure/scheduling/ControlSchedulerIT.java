package io.github.egeozdemirr.corebank.itgc.infrastructure.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import io.github.egeozdemirr.corebank.itgc.application.ControlRunSummary;
import io.github.egeozdemirr.corebank.itgc.application.ControlRuns;
import io.github.egeozdemirr.corebank.itgc.application.ItgcControl;
import io.github.egeozdemirr.corebank.itgc.application.UserDirectory;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.itgc.support.TestRuns;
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

    @MockitoBean
    private UserDirectory directory;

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

    private ItgcControl sodControl() {
        return controls.stream().filter(control -> control.definition().id().equals(TestRuns.SOD)).findFirst()
                .orElseThrow();
    }

    private List<ControlRunSummary> sodRuns() {
        return runs.latest(TestRuns.SOD, 100);
    }
}
