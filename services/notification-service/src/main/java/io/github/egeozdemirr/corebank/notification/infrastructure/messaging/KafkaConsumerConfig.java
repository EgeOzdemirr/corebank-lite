package io.github.egeozdemirr.corebank.notification.infrastructure.messaging;

import io.github.egeozdemirr.corebank.notification.domain.transfer.InvalidTransferOutcomeException;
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
 * Error handling of the notification consumer (ADR-0010). Spring Boot's listener container factory picks up the error
 * handler bean.
 *
 * <ul>
 *   <li>An invalid event can never be notified: it goes straight to the dead-letter topic, with an ERROR log line.</li>
 *   <li>Every failed attempt is logged as a WARN line; the error handler itself retries silently.</li>
 *   <li>Anything else, typically the database being away, is retried with a growing wait and without a limit. The
 *       partition waits meanwhile: skipping an event would leave a holder silently uninformed, while a stalled
 *       partition shows up as consumer lag and catches up once the cause is gone.</li>
 * </ul>
 */
@Configuration
@EnableConfigurationProperties(NotificationConsumerProperties.class)
class KafkaConsumerConfig {

    /** Lets Kafka choose the partition of the dead-letter topic from the message key (the account id). */
    private static final int ANY_PARTITION = -1;

    static final String DEAD_LETTERED_METER = "corebank.consumer.dead.lettered";

    @Bean
    DefaultErrorHandler notificationErrorHandler(KafkaOperations<?, ?> kafkaOperations,
                                                 NotificationConsumerProperties properties,
                                                 MeterRegistry meters) {
        DeadLetterPublishingRecoverer deadLetterPublisher = new DeadLetterPublishingRecoverer(kafkaOperations,
                (message, exception) -> new TopicPartition(properties.deadLetterTopic(), ANY_PARTITION));
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(
                new DeadLetterLoggingRecoverer(deadLetterPublisher, deadLetteredCounter(meters)),
                unlimitedBackOff(properties));
        errorHandler.addNotRetryableExceptions(InvalidTransferOutcomeException.class);
        errorHandler.setRetryListeners(new FailedAttemptLogger());
        return errorHandler;
    }

    /**
     * One counter for the whole consumer, registered at zero on startup: a counter that appeared only with its first
     * dead letter, for instance one per topic, would start at one, and Prometheus's {@code increase} cannot see an
     * increase in a series' first sample. The topic is in the ERROR line instead (ADR-0018).
     */
    static Counter deadLetteredCounter(MeterRegistry meters) {
        return Counter.builder(DEAD_LETTERED_METER)
                .description("Events sent to the dead-letter topic because they can never be processed")
                .register(meters);
    }

    /**
     * Replaces Spring Boot's default listener, which logs the key and the whole message of every failed send at ERROR
     * level. Dead-lettered messages carry IBANs and names, which must never reach a log (KVKK).
     */
    @Bean
    ProducerListener<Object, Object> kafkaProducerListener() {
        LoggingProducerListener<Object, Object> listener = new LoggingProducerListener<>();
        listener.setIncludeContents(false);
        return listener;
    }

    /** No attempt or time limit: an event is retried until its holders are notified. */
    static ExponentialBackOff unlimitedBackOff(NotificationConsumerProperties properties) {
        ExponentialBackOff backOff = new ExponentialBackOff(properties.initialBackoff().toMillis(),
                properties.backoffMultiplier());
        backOff.setMaxInterval(properties.maxBackoff().toMillis());
        return backOff;
    }
}
