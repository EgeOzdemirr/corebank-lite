package io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Metrics of the scheduled jobs (ADR-0018). */
@Configuration
@EnableConfigurationProperties(ScheduledJobMonitoringProperties.class)
class MonitoringConfig {

    @Bean
    ScheduledJobMetrics scheduledJobMetrics(MeterRegistry meters, Clock clock,
                                            ScheduledJobMonitoringProperties properties) {
        return new ScheduledJobMetrics(meters, clock, properties);
    }
}
