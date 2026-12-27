package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How refused requests reach the audit trail (ADR-0036).
 *
 * @param queueCapacity   refused requests with a known user that wait for Kafka; one more than that is lost and counted
 * @param summaryInterval how often the requests without a valid token are counted into one event for each path template
 * @param retryPause      wait before what Kafka did not take is sent again
 * @param shutdownDrain   how long a stopping gateway still tries to send what waits
 */
@ConfigurationProperties("corebank.gateway.refusals")
public record RefusalProperties(int queueCapacity, Duration summaryInterval, Duration retryPause,
                                Duration shutdownDrain) {

    private static final int MIN_QUEUE_CAPACITY = 1;

    public RefusalProperties {
        if (queueCapacity < MIN_QUEUE_CAPACITY) {
            throw new IllegalArgumentException("corebank.gateway.refusals.queue-capacity must be at least 1");
        }
        Objects.requireNonNull(summaryInterval, "summaryInterval");
        Objects.requireNonNull(retryPause, "retryPause");
        Objects.requireNonNull(shutdownDrain, "shutdownDrain");
    }
}
