package io.github.egeozdemirr.corebank.itgc.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.itgc.application.EvidenceKeyService;
import io.github.egeozdemirr.corebank.itgc.domain.pack.KeyDestruction;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import java.time.Clock;
import java.time.Duration;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.IntervalTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

/**
 * Destroys the keys of evidence packs whose retention period has ended (ADR-0034), one instance at a time (ADR-0008).
 * The packs stay.
 */
@Component
@EnableConfigurationProperties(PackRetentionProperties.class)
class PackRetentionJob implements SchedulingConfigurer {

    private static final Logger LOG = LoggerFactory.getLogger(PackRetentionJob.class);

    private final EvidenceKeyService keys;
    private final PackRetentionProperties properties;
    private final ScheduledJobMetrics jobMetrics;
    private final LockingTaskExecutor locks;
    private final Clock clock;

    PackRetentionJob(EvidenceKeyService keys, PackRetentionProperties properties, ScheduledJobMetrics jobMetrics,
                     LockingTaskExecutor locks, Clock clock) {
        this.keys = keys;
        this.properties = properties;
        this.jobMetrics = jobMetrics;
        this.locks = locks;
        this.clock = clock;
        jobMetrics.requireMonitored(KeyDestruction.JOB);
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(new IntervalTask(this::runLocked, properties.interval(),
                properties.initialDelay()));
    }

    void runLocked() {
        Runnable measured = () -> jobMetrics.run(KeyDestruction.JOB, this::destroyDueKeys);
        locks.executeWithLock(measured, new LockConfiguration(clock.instant(), KeyDestruction.JOB,
                properties.lockAtMostFor(), Duration.ZERO));
    }

    /** A full batch means there may be more. */
    private void destroyDueKeys() {
        int total = 0;
        int destroyed;
        do {
            destroyed = keys.destroyDue(properties.batchSize());
            total += destroyed;
        } while (destroyed == properties.batchSize());
        if (total > 0) {
            LOG.info("Evidence pack retention finished: {} keys destroyed", total);
        }
    }
}
