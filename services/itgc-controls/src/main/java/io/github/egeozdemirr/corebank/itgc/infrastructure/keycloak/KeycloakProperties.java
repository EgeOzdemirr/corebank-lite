package io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The realm the access controls test (ADR-0033).
 *
 * @param adminUri             the realm in Keycloak's admin API, such as http://localhost:8180/admin/realms/corebank
 * @param requestTimeout       longest wait for Keycloak to connect and to answer one request
 * @param pageSize             accounts asked for at a time
 * @param ownClient            this service's client, whose own roles must be visible before any other answer counts
 * @param serviceClients       the clients with a service account: Keycloak lists none of them among the users
 * @param privilegedRealmRoles realm roles that make whoever holds one a privileged account
 * @param ordinaryRealmRoles   roles Keycloak gives every account, left out of the report
 * @param roleChangeWindow     how far back role changes are read; the realm keeps them for 90 days
 * @param customersGroup       the group whose members are customers, not staff
 * @param ownLoginWithin       how recent this service's own login on record must be; longer than a token lives
 */
@ConfigurationProperties("corebank.itgc.keycloak")
record KeycloakProperties(URI adminUri, Duration requestTimeout, int pageSize, String ownClient,
                          List<String> serviceClients, Set<String> privilegedRealmRoles,
                          Set<String> ordinaryRealmRoles, Duration roleChangeWindow, String customersGroup,
                          Duration ownLoginWithin) {

    KeycloakProperties {
        Objects.requireNonNull(adminUri, "adminUri");
        Objects.requireNonNull(requestTimeout, "requestTimeout");
        Objects.requireNonNull(ownClient, "ownClient");
        Objects.requireNonNull(roleChangeWindow, "roleChangeWindow");
        Objects.requireNonNull(customersGroup, "customersGroup");
        Objects.requireNonNull(ownLoginWithin, "ownLoginWithin");
        serviceClients = List.copyOf(serviceClients);
        privilegedRealmRoles = Set.copyOf(privilegedRealmRoles);
        ordinaryRealmRoles = Set.copyOf(ordinaryRealmRoles);
        if (pageSize <= 0) {
            throw new IllegalArgumentException("corebank.itgc.keycloak.page-size must be positive");
        }
        if (!serviceClients.contains(ownClient)) {
            throw new IllegalArgumentException("corebank.itgc.keycloak.service-clients must name " + ownClient);
        }
    }
}
