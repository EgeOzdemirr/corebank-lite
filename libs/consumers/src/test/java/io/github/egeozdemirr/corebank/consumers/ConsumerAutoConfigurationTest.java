package io.github.egeozdemirr.corebank.consumers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.event.ConsumerStartedEvent;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.MessageListenerContainer;

/** The library in a Spring Boot application with Kafka, as a consuming service has it; no broker is needed. */
class ConsumerAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(KafkaAutoConfiguration.class, ConsumerAutoConfiguration.class))
            .withBean(MeterRegistry.class, SimpleMeterRegistry::new);

    @Test
    void everyListenerContainer_retriesRefusedCredentialsInsteadOfStopping() {
        contextRunner.run(context -> assertThat(newContainer(context.getBean(
                ConcurrentKafkaListenerContainerFactory.class)).getContainerProperties()
                .getAuthExceptionRetryInterval()).isEqualTo(Duration.ofSeconds(10)));
    }

    @Test
    void retryInterval_isASetting() {
        contextRunner.withPropertyValues("corebank.consumers.auth-retry-interval=3s")
                .run(context -> assertThat(newContainer(context.getBean(
                        ConcurrentKafkaListenerContainerFactory.class)).getContainerProperties()
                        .getAuthExceptionRetryInterval()).isEqualTo(Duration.ofSeconds(3)));
    }

    @Test
    void retryIntervalOfZero_stopsTheStartup() {
        contextRunner.withPropertyValues("corebank.consumers.auth-retry-interval=0s")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void consumerEvents_reachTheMetric() {
        contextRunner.run(context -> {
            MessageListenerContainer container = mock(MessageListenerContainer.class);
            when(container.getListenerId()).thenReturn("audit-trail");

            context.publishEvent(new ConsumerStartedEvent(container, container));

            assertThat(context.getBean(MeterRegistry.class).get(ConsumerStateMetrics.METER).gauge().value())
                    .isEqualTo(1.0);
        });
    }

    private static ConcurrentMessageListenerContainer<?, ?> newContainer(
            ConcurrentKafkaListenerContainerFactory<?, ?> factory) {
        return factory.createContainer("banking.example.v1");
    }
}
