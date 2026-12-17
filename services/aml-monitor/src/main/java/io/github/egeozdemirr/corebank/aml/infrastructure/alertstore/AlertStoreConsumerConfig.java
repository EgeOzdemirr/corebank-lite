package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import io.github.egeozdemirr.corebank.aml.domain.alert.InvalidAlertException;
import io.micrometer.core.instrument.Counter;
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
 * Error handling of the alert store's consumer (ADR-0010). Spring Boot's listener container factory picks up the
 * error handler bean.
 *
 * <ul>
 *   <li>An invalid alert event can never be stored: it goes straight to the dead-letter topic, with an ERROR line.</li>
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

    static final String DEAD_LETTERED_METER = "corebank.consumer.dead.lettered";

    @Bean
    DefaultErrorHandler alertStoreErrorHandler(KafkaOperations<?, ?> kafkaOperations, AlertStoreProperties properties,
                                               MeterRegistry meters) {
        DeadLetterPublishingRecoverer deadLetterPublisher = new DeadLetterPublishingRecoverer(kafkaOperations,
                (message, exception) -> new TopicPartition(properties.deadLetterTopic(), ANY_PARTITION));
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(
                new DeadLetterLoggingRecoverer(deadLetterPublisher, deadLetteredCounter(meters)),
                unlimitedBackOff(properties));
        errorHandler.addNotRetryableExceptions(InvalidAlertException.class);
        errorHandler.setRetryListeners(new FailedAttemptLogger());
        return errorHandler;
    }

    /**
     * One counter for the consumer, registered at zero on startup, so Prometheus's {@code increase} sees the first dead
     * letter (ADR-0018). The topic is in the ERROR line instead.
     */
    static Counter deadLetteredCounter(MeterRegistry meters) {
        return Counter.builder(DEAD_LETTERED_METER)
                .description("Events sent to the dead-letter topic because they can never be processed")
                .register(meters);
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
