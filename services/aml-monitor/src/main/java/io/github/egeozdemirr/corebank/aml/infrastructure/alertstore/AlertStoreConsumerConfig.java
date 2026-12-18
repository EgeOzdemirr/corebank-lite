package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import io.github.egeozdemirr.corebank.aml.domain.alert.InvalidAlertException;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.DeadLetters;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.common.TopicPartition;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.LoggingProducerListener;
import org.springframework.kafka.support.ProducerListener;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * Error handling of aml-monitor's plain consumers, the alert store and the parties' hold (ADR-0010, ADR-0030). Spring
 * Boot's listener container factory picks up the error handler bean, so both get it.
 *
 * <ul>
 *   <li>An invalid event can never be stored: it goes straight to the dead-letter topic, with an ERROR line.</li>
 *   <li>Every failed attempt is logged as a WARN line; the error handler itself retries silently.</li>
 *   <li>Anything else, such as the database being away or a rule version not registered yet, is retried with a
 *       growing wait and without a limit. The partition waits meanwhile: a skipped alert would be lost.</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AlertStoreProperties.class)
class AlertStoreConsumerConfig {

    /** Lets Kafka choose the partition of the dead-letter topic from the message key (the account id). */
    private static final int ANY_PARTITION = -1;

    @Bean
    DefaultErrorHandler alertStoreErrorHandler(KafkaOperations<?, ?> kafkaOperations, AlertStoreProperties properties,
                                               MeterRegistry meters) {
        DeadLetterPublishingRecoverer deadLetterPublisher = new DeadLetterPublishingRecoverer(kafkaOperations,
                (message, exception) -> new TopicPartition(properties.deadLetterTopic(), ANY_PARTITION));
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(
                new DeadLetterLoggingRecoverer(deadLetterPublisher, DeadLetters.counter(meters)),
                unlimitedBackOff(properties));
        errorHandler.addNotRetryableExceptions(InvalidAlertException.class, InvalidEventException.class);
        errorHandler.setRetryListeners(new FailedAttemptLogger());
        return errorHandler;
    }

    /** Replaces Spring Boot's default listener, which logs the key and the whole message of every failed send. */
    @Bean
    ProducerListener<Object, Object> kafkaProducerListener() {
        LoggingProducerListener<Object, Object> listener = new LoggingProducerListener<>();
        listener.setIncludeContents(false);
        return listener;
    }

    /** No attempt or time limit: an alert is retried until it is stored. */
    static ExponentialBackOff unlimitedBackOff(AlertStoreProperties properties) {
        ExponentialBackOff backOff = new ExponentialBackOff(properties.initialBackoff().toMillis(),
                properties.backoffMultiplier());
        backOff.setMaxInterval(properties.maxBackoff().toMillis());
        return backOff;
    }
}
