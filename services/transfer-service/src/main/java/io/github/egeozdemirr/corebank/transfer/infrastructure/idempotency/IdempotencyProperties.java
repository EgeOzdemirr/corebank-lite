package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param retention how long a completed request is remembered and replayed (24 h)
 * @param lease     how long a request may hold its key while it runs; far above the slowest request (posting budget
 *                  plus account lookups), so a crashed request blocks its key for this long and not for a day
 */
@ConfigurationProperties("corebank.transfer.idempotency")
public record IdempotencyProperties(Duration retention, Duration lease) {

    public IdempotencyProperties {
        Objects.requireNonNull(retention, "retention");
        Objects.requireNonNull(lease, "lease");
    }
}
