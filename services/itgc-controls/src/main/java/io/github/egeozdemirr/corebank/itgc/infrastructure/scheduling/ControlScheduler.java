package io.github.egeozdemirr.corebank.itgc.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.itgc.application.ItgcControl;
import io.github.egeozdemirr.corebank.itgc.application.RunControlService;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.Concluded;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.SourceUnavailable;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.infrastructure.config.ControlProperties;
import io.github.egeozdemirr.corebank.jobs.RunOutcome;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.IntervalTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

/**
 * Runs every control on its own schedule, one instance at a time (ADR-0008): each control is a job named after it, such
 * as itgc-sod-01, with its own lock and metrics (ADR-0018). A run that could not read its source counts as failed, so
 * a control that gives no verdict for long raises CorebankJobStale.
 */
@Component
class ControlScheduler implements SchedulingConfigurer {

    private static final Logger LOG = LoggerFactory.getLogger(ControlScheduler.class);

    private final List<ItgcControl> controls;
    private final RunControlService runs;
    private final ControlProperties properties;
    private final ScheduledJobMetrics jobMetrics;
    private final LockingTaskExecutor locks;
    private final Clock clock;

    ControlScheduler(List<ItgcControl> controls, RunControlService runs, ControlProperties properties,
                     ScheduledJobMetrics jobMetrics, LockingTaskExecutor locks, Clock clock) {
        this.controls = List.copyOf(controls);
        this.runs = runs;
        this.properties = properties;
        this.jobMetrics = jobMetrics;
        this.locks = locks;
        this.clock = clock;
        controls.forEach(control -> jobMetrics.requireMonitored(control.definition().id().jobName()));
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        controls.forEach(control -> registrar.addFixedDelayTask(new IntervalTask(() -> runLocked(control),
                properties.interval(), properties.initialDelay())));
    }

    void runLocked(ItgcControl control) {
        String job = control.definition().id().jobName();
        Runnable measured = () -> jobMetrics.runWithOutcome(job, () -> run(control));
        locks.executeWithLock(measured,
                new LockConfiguration(clock.instant(), job, properties.lockAtMostFor(), Duration.ZERO));
    }

    private RunOutcome run(ItgcControl control) {
        ControlRun run = runs.run(control);
        ControlId id = run.control().id();
        return switch (run.result()) {
            case SourceUnavailable unavailable -> {
                LOG.warn("Control finished without a verdict: control={}, run={}, reason={}", id, run.id(),
                        unavailable.reason());
                yield RunOutcome.FAILED;
            }
            case Concluded concluded -> {
                LOG.info("Control finished: control={}, run={}, outcome={}, unavailableTests={}", id, run.id(),
                        run.outcome(), concluded.unavailableTests());
                yield outcomeOf(concluded);
            }
        };
    }

    /**
     * A test without an answer fails the job, so somebody is called, except where only time can help: records too young
     * would raise the alarm for weeks, and the runs say so anyway.
     */
    private static RunOutcome outcomeOf(Concluded concluded) {
        return concluded.unavailableTests().stream()
                .allMatch(test -> test.reason() == UnavailableReason.OBSERVED_TOO_SHORT)
                ? RunOutcome.SUCCEEDED : RunOutcome.FAILED;
    }
}
