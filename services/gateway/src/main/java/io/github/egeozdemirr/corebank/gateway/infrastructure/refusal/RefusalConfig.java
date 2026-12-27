package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.ProducerListener;
import tools.jackson.databind.json.JsonMapper;

/** Brings requests answered 401 or 403 into the audit trail (ADR-0036). */
@Configuration
@EnableConfigurationProperties(RefusalProperties.class)
class RefusalConfig {

    @Bean
    RefusalMetrics refusalMetrics(MeterRegistry meters) {
        return new RefusalMetrics(meters);
    }

    @Bean
    RefusalRecorder refusalRecorder(RefusalProperties properties, RefusalMetrics metrics) {
        return new RefusalRecorder(properties.queueCapacity(), metrics);
    }

    @Bean
    RefusedRequestFilter refusedRequestFilter(RefusalRecorder recorder) {
        return new RefusedRequestFilter(recorder, Clock.systemUTC());
    }

    @Bean
    RefusalPublisher refusalPublisher(RefusalRecorder recorder, JsonMapper jsonMapper,
                                      KafkaTemplate<String, String> kafkaTemplate, RefusalMetrics metrics,
                                      RefusalProperties properties) {
        return new RefusalPublisher(recorder, new RefusalMessages(jsonMapper), new KafkaRefusalSender(kafkaTemplate),
                metrics, properties);
    }

    /**
     * Replaces Spring Boot's default listener, which logs the key and the message of every failed send: both name the
     * user. {@link KafkaRefusalSender} logs the error type.
     */
    @Bean
    ProducerListener<Object, Object> kafkaProducerListener() {
        return new ProducerListener<>() { };
    }
}
