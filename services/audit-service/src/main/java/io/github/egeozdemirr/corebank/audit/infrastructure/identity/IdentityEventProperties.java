package io.github.egeozdemirr.corebank.audit.infrastructure.identity;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How Keycloak's events are read (ADR-0035).
 *
 * @param adminUri       the realm in Keycloak's admin API, such as http://localhost:8180/admin/realms/corebank
 * @param requestTimeout longest wait for Keycloak to connect and to answer one request
 * @param pageSize       events asked for and recorded at a time; other records wait for the chain meanwhile
 * @param overlap        how far back every run reads again, for events Keycloak stored late
 * @param keptFor        how long an event is certain to be there; a little less than the realm keeps it
 */
@ConfigurationProperties("corebank.audit.identity-events")
record IdentityEventProperties(URI adminUri, Duration requestTimeout, int pageSize, Duration overlap,
                               Duration keptFor) {

    IdentityEventProperties {
        Objects.requireNonNull(adminUri, "adminUri");
        Objects.requireNonNull(requestTimeout, "requestTimeout");
    }
}
