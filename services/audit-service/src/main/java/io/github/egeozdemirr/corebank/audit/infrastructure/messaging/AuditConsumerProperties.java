package io.github.egeozdemirr.corebank.audit.infrastructure.messaging;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Error handling of the audit consumer (ADR-0010). The consumer group and offset reset live under
 * {@code spring.kafka.consumer}.
 *
 * @param deadLetterTopic   where events that can never be recorded go
 * @param initialBackoff    wait after the first failed attempt to record an event
 * @param backoffMultiplier factor applied to the wait after every further failure
 * @param maxBackoff        longest wait between two attempts; must stay well below the consumer's
 *                          {@code max.poll.interval.ms}, or the broker takes its partitions away while it waits
 */
@ConfigurationProperties("corebank.audit.consumer")
public record AuditConsumerProperties(String deadLetterTopic, Duration initialBackoff, int backoffMultiplier,
                                      Duration maxBackoff) {

    public AuditConsumerProperties {
        Objects.requireNonNull(deadLetterTopic, "deadLetterTopic");
        Objects.requireNonNull(initialBackoff, "initialBackoff");
        Objects.requireNonNull(maxBackoff, "maxBackoff");
    }
}
