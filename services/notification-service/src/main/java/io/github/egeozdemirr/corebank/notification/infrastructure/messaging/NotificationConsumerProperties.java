package io.github.egeozdemirr.corebank.notification.infrastructure.messaging;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Error handling of the notification consumer (ADR-0010). The consumer group and offset reset live under
 * {@code spring.kafka.consumer}.
 *
 * @param deadLetterTopic   where events that can never be notified go
 * @param initialBackoff    wait after the first failed attempt to notify
 * @param backoffMultiplier factor applied to the wait after every further failure
 * @param maxBackoff        longest wait between two attempts; must stay well below the consumer's
 *                          {@code max.poll.interval.ms}, or the broker takes its partitions away while it waits
 */
@ConfigurationProperties("corebank.notification.consumer")
public record NotificationConsumerProperties(String deadLetterTopic, Duration initialBackoff, int backoffMultiplier,
                                      Duration maxBackoff) {

    public NotificationConsumerProperties {
        Objects.requireNonNull(deadLetterTopic, "deadLetterTopic");
        Objects.requireNonNull(initialBackoff, "initialBackoff");
        Objects.requireNonNull(maxBackoff, "maxBackoff");
    }
}
