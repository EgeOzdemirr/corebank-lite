package io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The realm the access controls test (ADR-0033).
 *
 * @param adminUri       the realm in Keycloak's admin API, such as http://localhost:8180/admin/realms/corebank
 * @param requestTimeout longest wait for Keycloak to connect and to answer one request
 * @param pageSize       accounts asked for at a time
 * @param ownClient      this service's client, whose own roles must be visible before any other answer counts
 * @param serviceClients the clients with a service account: Keycloak lists none of them among the users
 */
@ConfigurationProperties("corebank.itgc.keycloak")
record KeycloakProperties(URI adminUri, Duration requestTimeout, int pageSize, String ownClient,
                          List<String> serviceClients) {

    KeycloakProperties {
        Objects.requireNonNull(adminUri, "adminUri");
        Objects.requireNonNull(requestTimeout, "requestTimeout");
        Objects.requireNonNull(ownClient, "ownClient");
        serviceClients = List.copyOf(serviceClients);
        if (pageSize <= 0) {
            throw new IllegalArgumentException("corebank.itgc.keycloak.page-size must be positive");
        }
        if (!serviceClients.contains(ownClient)) {
            throw new IllegalArgumentException("corebank.itgc.keycloak.service-clients must name " + ownClient);
        }
    }
}
