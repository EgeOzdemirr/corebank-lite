package io.github.egeozdemirr.corebank.consumers;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.Properties;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ContainerCustomizer;
import org.springframework.kafka.config.StreamsBuilderFactoryBean;
import org.springframework.kafka.config.StreamsBuilderFactoryBeanConfigurer;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;

/**
 * Gives a service that depends on this library consumers that keep consuming and a metric that shows when they do not
 * (ADR-0010, ADR-0018).
 *
 * <p>Without a retry interval, Spring Kafka stops a consumer for good the first time Kafka refuses its credentials or
 * its access, and the service stays healthy while it consumes nothing. That happens whenever Kafka comes back without
 * the service's user yet, as a recreated broker does until kafka-init has run (docs/performance.md). With the interval
 * the consumer waits and polls again, from its committed offset, so no event is skipped.
 *
 * <p>A Kafka Streams application of the service gets the same treatment when Kafka Streams is on its class path:
 * a failed stream thread is replaced after the same interval, and the same metric reports it
 * ({@link StreamsConsumerMonitor}, ADR-0028).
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

    /** Only for a service with Kafka Streams; the others never load these classes. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.apache.kafka.streams.KafkaStreams")
    static class StreamsMonitoring {

        private static final String APPLICATION_ID = "application.id";

        /** Applied by Spring Kafka to every Streams application the service defines. */
        @Bean
        StreamsBuilderFactoryBeanConfigurer streamsConsumerMonitoring(ConsumerStateMetrics metrics,
                ConsumerMonitoringProperties properties) {
            return factoryBean -> {
                StreamsConsumerMonitor monitor = new StreamsConsumerMonitor(applicationId(factoryBean), metrics,
                        properties.authRetryInterval());
                factoryBean.setStateListener(monitor);
                factoryBean.setStreamsUncaughtExceptionHandler(monitor);
            };
        }

        private static String applicationId(StreamsBuilderFactoryBean factoryBean) {
            Properties configuration = factoryBean.getStreamsConfiguration();
            String applicationId = configuration == null ? null : configuration.getProperty(APPLICATION_ID);
            if (applicationId == null || applicationId.isBlank()) {
                throw new IllegalStateException(
                        "A Kafka Streams application needs spring.kafka.streams.application-id");
            }
            return applicationId;
        }
    }
}
