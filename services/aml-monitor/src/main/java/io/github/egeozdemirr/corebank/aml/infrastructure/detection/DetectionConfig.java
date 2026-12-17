package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.event.MonitoredEvent;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.KStream;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafkaStreams;
import tools.jackson.databind.json.JsonMapper;

/**
 * The detection application: Spring Kafka builds the topology on its {@link StreamsBuilder} and starts it with the
 * settings under {@code spring.kafka.streams} (application id under the group prefix, exactly once). libs/consumers
 * replaces failed stream threads and reports whether it consumes (ADR-0010, ADR-0028).
 */
@Configuration(proxyBeanMethods = false)
@EnableKafkaStreams
@EnableConfigurationProperties(DetectionProperties.class)
class DetectionConfig {

    static final String DEAD_LETTERED_METER = "corebank.consumer.dead.lettered";

    @Bean
    KStream<String, MonitoredEvent> monitoredEvents(StreamsBuilder builder, JsonMapper jsonMapper,
                                                    DetectionProperties properties, MeterRegistry meters) {
        return new DetectionTopology(new EventEnvelopeReader(jsonMapper), properties, deadLetteredCounter(meters))
                .monitoredEvents(builder);
    }

    /**
     * The same counter as the listeners' (ADR-0018), registered at zero on startup: Prometheus's {@code increase}
     * cannot see an increase in a series' first sample. The topic is in the ERROR line instead.
     */
    static Counter deadLetteredCounter(MeterRegistry meters) {
        return Counter.builder(DEAD_LETTERED_METER)
                .description("Events sent to the dead-letter topic because they can never be processed")
                .register(meters);
    }
}
