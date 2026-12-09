package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How the gateway tells clients apart for the limit per client address (ADR-0015).
 *
 * @param trustedProxies     proxies whose {@code X-Forwarded-For} is believed: addresses, CIDR ranges or host names;
 *                           none by default, so a request counts under the address it came from
 * @param proxyLookupInterval how often the host names among them are resolved again
 */
@ConfigurationProperties("corebank.gateway.client-address")
public record ClientAddressProperties(List<String> trustedProxies, Duration proxyLookupInterval) {

    public ClientAddressProperties {
        trustedProxies = trustedProxies == null ? List.of() : List.copyOf(trustedProxies);
        Objects.requireNonNull(proxyLookupInterval, "corebank.gateway.client-address.proxy-lookup-interval");
        if (proxyLookupInterval.isNegative() || proxyLookupInterval.isZero()) {
            throw new IllegalArgumentException(
                    "corebank.gateway.client-address.proxy-lookup-interval must be positive");
        }
    }
}
