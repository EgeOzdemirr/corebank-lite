package io.github.egeozdemirr.corebank.consumers;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How a consumer behaves when Kafka refuses its credentials or its access (ADR-0010).
 *
 * @param authRetryInterval how long a consumer waits before it polls again after Kafka refused it; it never stops
 */
@ConfigurationProperties("corebank.consumers")
public record ConsumerMonitoringProperties(@DefaultValue("10s") Duration authRetryInterval) {

    public ConsumerMonitoringProperties {
        if (authRetryInterval == null || authRetryInterval.isNegative() || authRetryInterval.isZero()) {
            throw new IllegalArgumentException("corebank.consumers.auth-retry-interval must be positive");
        }
    }
}
