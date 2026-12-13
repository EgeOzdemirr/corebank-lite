package io.github.egeozdemirr.corebank.consumers;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.ContainerCustomizer;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;

/**
 * Gives a service that depends on this library consumers that keep consuming and a metric that shows when they do not
 * (ADR-0010, ADR-0018).
 *
 * <p>Without a retry interval, Spring Kafka stops a consumer for good the first time Kafka refuses its credentials or
 * its access, and the service stays healthy while it consumes nothing. That happens whenever Kafka comes back without
 * the service's user yet, as a recreated broker does until kafka-init has run (docs/performance.md). With the interval
 * the consumer waits and polls again, from its committed offset, so no event is skipped.
 */
@AutoConfiguration
@EnableConfigurationProperties(ConsumerMonitoringProperties.class)
public class ConsumerAutoConfiguration {

    /** Applied by Spring Boot to every container its listener container factory creates. */
    @Bean
    ContainerCustomizer<Object, Object, ConcurrentMessageListenerContainer<Object, Object>> authRetryCustomizer(
            ConsumerMonitoringProperties properties) {
        return container -> container.getContainerProperties()
                .setAuthExceptionRetryInterval(properties.authRetryInterval());
    }

    @Bean
    ConsumerStateMetrics consumerStateMetrics(MeterRegistry meters) {
        return new ConsumerStateMetrics(meters);
    }
}
