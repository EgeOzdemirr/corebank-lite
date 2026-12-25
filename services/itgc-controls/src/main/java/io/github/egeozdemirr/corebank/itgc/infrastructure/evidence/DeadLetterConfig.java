package io.github.egeozdemirr.corebank.itgc.infrastructure.evidence;

import io.github.egeozdemirr.corebank.itgc.application.RecordEvidenceService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.common.TopicPartition;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * Error handling of the consumer (ADR-0010): an invalid event goes to the dead-letter topic at once, everything else is
 * retried without a limit. This is the only class here that sends anything to Kafka itself, and only to that topic
 * (IndependenceRules); the results of the controls go through the outbox.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EvidenceProperties.class)
class DeadLetterConfig {

    static final String DEAD_LETTERED_METER = "corebank.consumer.dead.lettered";
    /** Lets Kafka choose the partition from the message key. */
    private static final int ANY_PARTITION = -1;

    @Bean
    DefaultErrorHandler evidenceErrorHandler(KafkaOperations<?, ?> kafka, EvidenceProperties properties,
                                             EvidenceReaders readers, RecordEvidenceService evidence,
                                             MeterRegistry meters) {
        UnreadableEvents unreadable = new UnreadableEvents(readers, evidence, new DeadLetterPublishingRecoverer(kafka,
                (message, exception) -> new TopicPartition(properties.deadLetterTopic(), ANY_PARTITION)),
                deadLetteredCounter(meters));
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(unreadable, unlimitedBackOff(properties));
        errorHandler.addNotRetryableExceptions(InvalidEventException.class);
        errorHandler.setRetryListeners(unreadable);
        return errorHandler;
    }

    /** At zero from the start: Prometheus cannot see an increase in a series' first sample (ADR-0018). */
    private static Counter deadLetteredCounter(MeterRegistry meters) {
        return Counter.builder(DEAD_LETTERED_METER)
                .description("Events sent to the dead-letter topic because they can never be processed")
                .register(meters);
    }

    private static ExponentialBackOff unlimitedBackOff(EvidenceProperties properties) {
        ExponentialBackOff backOff = new ExponentialBackOff(properties.initialBackoff().toMillis(),
                properties.backoffMultiplier());
        backOff.setMaxInterval(properties.maxBackoff().toMillis());
        return backOff;
    }
}
