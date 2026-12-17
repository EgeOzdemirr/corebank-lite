package io.github.egeozdemirr.corebank.consumers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafkaStreams;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.StreamsBuilderFactoryBean;
import org.springframework.kafka.config.StreamsBuilderFactoryBeanConfigurer;
import org.springframework.kafka.event.ConsumerStartedEvent;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.MessageListenerContainer;

/** The library in a Spring Boot application with Kafka, as a consuming service has it; no broker is needed. */
class ConsumerAutoConfigurationTest {

    private static final String STREAMS_APPLICATION_ID = "corebank.example.detection";
    private static final String[] STREAMS_PROPERTIES = {
        "spring.kafka.streams.application-id=" + STREAMS_APPLICATION_ID,
        "spring.kafka.streams.auto-startup=false",
    };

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

    @Test
    void streamsApplication_isMonitored_andItsFailedThreadsAreReplaced() {
        contextRunner.withUserConfiguration(StreamsApplication.class)
                .withPropertyValues(STREAMS_PROPERTIES)
                .run(context -> {
                    StreamsBuilderFactoryBean factoryBean = context.getBean(StreamsBuilderFactoryBean.class);

                    assertThat(factoryBean.getStreamsUncaughtExceptionHandler())
                            .isInstanceOf(StreamsConsumerMonitor.class);
                    assertThat(context.getBean(MeterRegistry.class).get(ConsumerStateMetrics.METER)
                            .tag(ConsumerStateMetrics.CONSUMER_TAG, STREAMS_APPLICATION_ID).gauge().value()).isZero();
                });
    }

    @Test
    void serviceWithoutKafkaStreams_startsWithoutTheStreamsMonitoring() {
        contextRunner.withClassLoader(new FilteredClassLoader("org.apache.kafka.streams"))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(StreamsBuilderFactoryBeanConfigurer.class);
                });
    }

    @Test
    void streamsApplicationWithoutAnId_stopsTheStartup_namingTheSetting() {
        StreamsBuilderFactoryBeanConfigurer configurer = new ConsumerAutoConfiguration.StreamsMonitoring()
                .streamsConsumerMonitoring(new ConsumerStateMetrics(new SimpleMeterRegistry()),
                        new ConsumerMonitoringProperties(Duration.ofSeconds(10)));

        assertThatThrownBy(() -> configurer.configure(new StreamsBuilderFactoryBean()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spring.kafka.streams.application-id");
    }

    /** A service's Streams application; not started, so no broker is needed. */
    @Configuration(proxyBeanMethods = false)
    @EnableKafkaStreams
    static class StreamsApplication {
    }

    private static ConcurrentMessageListenerContainer<?, ?> newContainer(
            ConcurrentKafkaListenerContainerFactory<?, ?> factory) {
        return factory.createContainer("banking.example.v1");
    }
}
