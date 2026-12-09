package io.github.egeozdemirr.corebank.security;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The service account token a service sends to another service's internal API (ADR-0013). Setting
 * {@code registration-id} turns on {@link ServiceTokenAutoConfiguration}.
 *
 * @param registrationId      the client registration under {@code spring.security.oauth2.client.registration}, named
 *                            after the called service
 * @param requestTimeout      longest wait for Keycloak to connect and to answer one token request; the token is
 *                            requested inside a gRPC call, so this stays below the call deadline
 * @param refreshBeforeExpiry a cached token is replaced once it expires within this time, so no call carries a token
 *                            that runs out on its way
 */
@ConfigurationProperties(ServiceTokenProperties.PREFIX)
public record ServiceTokenProperties(String registrationId, Duration requestTimeout, Duration refreshBeforeExpiry) {

    static final String PREFIX = "corebank.security.service-token";

    public ServiceTokenProperties {
        Objects.requireNonNull(registrationId, "registrationId");
        Objects.requireNonNull(requestTimeout, "requestTimeout");
        Objects.requireNonNull(refreshBeforeExpiry, "refreshBeforeExpiry");
    }
}
