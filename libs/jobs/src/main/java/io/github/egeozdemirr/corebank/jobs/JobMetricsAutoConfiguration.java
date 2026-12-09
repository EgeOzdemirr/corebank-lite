package io.github.egeozdemirr.corebank.jobs;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Gives a service that depends on this library its {@link ScheduledJobMetrics}, from its meter registry, its clock and
 * corebank.jobs.monitoring.stale-after (ADR-0018). Without that setting the service does not start.
 */
@AutoConfiguration
@EnableConfigurationProperties(ScheduledJobMonitoringProperties.class)
public class JobMetricsAutoConfiguration {

    @Bean
    ScheduledJobMetrics scheduledJobMetrics(MeterRegistry meters, Clock clock,
                                            ScheduledJobMonitoringProperties properties) {
        return new ScheduledJobMetrics(meters, clock, properties);
    }
}
