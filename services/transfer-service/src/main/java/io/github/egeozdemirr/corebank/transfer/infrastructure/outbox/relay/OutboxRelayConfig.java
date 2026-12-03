package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.support.LoggingProducerListener;
import org.springframework.kafka.support.ProducerListener;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(OutboxRelayProperties.class)
class OutboxRelayConfig {

    /**
     * Replaces Spring Boot's default listener, which logs the key and the whole message of every failed send at ERROR
     * level. Outbox messages carry IBANs and names, which must never reach a log (KVKK); the error itself is still
     * logged, and the relay adds the event id.
     */
    @Bean
    ProducerListener<Object, Object> kafkaProducerListener() {
        LoggingProducerListener<Object, Object> listener = new LoggingProducerListener<>();
        listener.setIncludeContents(false);
        return listener;
    }
}
