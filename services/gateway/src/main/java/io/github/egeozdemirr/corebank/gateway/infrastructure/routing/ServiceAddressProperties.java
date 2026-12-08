package io.github.egeozdemirr.corebank.gateway.infrastructure.routing;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How long the gateway trusts a resolved service address (ADR-0024).
 *
 * @param cacheMaxTimeToLive the longest time a DNS answer for a service's host name is reused, whatever its own TTL
 */
@ConfigurationProperties("corebank.gateway.service-addresses")
public record ServiceAddressProperties(Duration cacheMaxTimeToLive) {

    private static final String CACHE_MAX_TIME_TO_LIVE = "corebank.gateway.service-addresses.cache-max-time-to-live";

    public ServiceAddressProperties {
        Objects.requireNonNull(cacheMaxTimeToLive, CACHE_MAX_TIME_TO_LIVE);
        if (cacheMaxTimeToLive.isNegative() || cacheMaxTimeToLive.isZero()) {
            throw new IllegalArgumentException(CACHE_MAX_TIME_TO_LIVE + " must be positive");
        }
    }
}
