package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the outbox relay (ADR-0007). The polling and cleanup intervals are read by the schedulers directly from
 * {@code corebank.outbox.relay.poll-interval} and {@code corebank.outbox.relay.cleanup-interval}.
 *
 * @param enabled          whether the scheduled relay and cleanup run; tests drive them directly instead
 * @param batchSize        outbox rows claimed per round and transaction
 * @param sendTimeout      longest wait for one Kafka acknowledgement; must exceed the producer's delivery timeout
 * @param retention        how long published rows are kept before the cleanup deletes them
 * @param cleanupBatchSize rows deleted per cleanup statement, so one run never holds a long lock
 */
@ConfigurationProperties("corebank.outbox.relay")
record OutboxRelayProperties(boolean enabled, int batchSize, Duration sendTimeout, Duration retention,
                             int cleanupBatchSize) {

    OutboxRelayProperties {
        requirePositive(batchSize, "batch-size");
        requirePositive(cleanupBatchSize, "cleanup-batch-size");
        requirePositive(sendTimeout, "send-timeout");
        requirePositive(retention, "retention");
    }

    private static void requirePositive(int value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException("corebank.outbox.relay." + name + " must be positive");
        }
    }

    private static void requirePositive(Duration value, String name) {
        Objects.requireNonNull(value, "corebank.outbox.relay." + name);
        if (value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("corebank.outbox.relay." + name + " must be positive");
        }
    }
}
