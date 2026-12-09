package io.github.egeozdemirr.corebank.jobs;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** A service gets the job metrics from its settings, and does not start without them. */
class JobMetricsAutoConfigurationTest {

    private final ApplicationContextRunner contexts = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JobMetricsAutoConfiguration.class))
            .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
            .withBean(Clock.class, () -> Clock.fixed(Instant.parse("2026-12-10T09:00:00Z"), ZoneOffset.UTC));

    @Test
    void jobsListedInTheSettings_areMonitored() {
        contexts.withPropertyValues("corebank.jobs.monitoring.stale-after.outbox-relay=5m")
                .run(context -> {
                    ScheduledJobMetrics metrics = context.getBean(ScheduledJobMetrics.class);
                    metrics.requireMonitored("outbox-relay");
                    assertThat(context.getBean(MeterRegistry.class).find(ScheduledJobMetrics.STALE_AFTER_METER)
                            .tag(ScheduledJobMetrics.JOB_TAG, "outbox-relay").gauge()).isNotNull();
                });
    }

    @Test
    void withoutMonitoringSettings_theServiceDoesNotStart() {
        contexts.run(context -> assertThat(context).hasFailed());
    }
}
