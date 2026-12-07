package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The request rate limits per user (ADR-0015).
 *
 * @param standard      every routed request that is not a transfer write
 * @param transferWrite creating, approving and rejecting transfers
 */
@ConfigurationProperties("corebank.gateway.rate-limit")
public record RateLimitProperties(Limit standard, Limit transferWrite) {

    public RateLimitProperties {
        Objects.requireNonNull(standard, "corebank.gateway.rate-limit.standard");
        Objects.requireNonNull(transferWrite, "corebank.gateway.rate-limit.transfer-write");
    }

    /**
     * A token bucket: it holds up to {@code burstCapacity} requests and refills {@code replenishRate} per second.
     *
     * @param replenishRate requests per second a user may keep sending; at least one
     * @param burstCapacity requests a user may send at once; at least the replenish rate
     */
    public record Limit(int replenishRate, int burstCapacity) {

        /** The Retry-After of a refused request promises one second; a slower refill would break that promise. */
        private static final int MIN_REPLENISH_RATE = 1;

        public Limit {
            if (replenishRate < MIN_REPLENISH_RATE) {
                throw new IllegalArgumentException("A rate limit's replenish-rate must be at least 1 per second");
            }
            if (burstCapacity < replenishRate) {
                throw new IllegalArgumentException("A rate limit's burst-capacity must be at least its replenish-rate");
            }
        }
    }
}
