package io.github.egeozdemirr.corebank.transfer.infrastructure.grpc;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The service account token transfer-service sends to account-service (ADR-0013).
 *
 * @param registrationId      the client registration under {@code spring.security.oauth2.client.registration}
 * @param requestTimeout      longest wait for Keycloak to connect and to answer one token request; the token is
 *                            requested inside a gRPC call, so this stays below the call deadline
 * @param refreshBeforeExpiry a cached token is replaced once it expires within this time, so no call carries a token
 *                            that runs out on its way
 */
@ConfigurationProperties("corebank.transfer.account-service.service-token")
public record ServiceTokenProperties(String registrationId, Duration requestTimeout, Duration refreshBeforeExpiry) {

    public ServiceTokenProperties {
        Objects.requireNonNull(registrationId, "registrationId");
        Objects.requireNonNull(requestTimeout, "requestTimeout");
        Objects.requireNonNull(refreshBeforeExpiry, "refreshBeforeExpiry");
    }
}
