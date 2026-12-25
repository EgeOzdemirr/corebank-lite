package io.github.egeozdemirr.corebank.itgc.infrastructure.operations;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * What the operations controls read through the gateway (ADR-0033).
 *
 * @param gatewayUri           the single entry point (ADR-0015), such as http://localhost:8083
 * @param tokenRegistration    the client registration whose token the services see; it opens nothing in Keycloak
 * @param requestTimeout       longest wait for one answer; audit-service walks its whole chain for one
 * @param pageSize             reconciliation runs asked for at a time, at most 100
 * @param reconciliationWithin how old the latest reconciliation run may be
 */
@ConfigurationProperties("corebank.itgc.operations")
record OperationsProperties(URI gatewayUri, String tokenRegistration, Duration requestTimeout, int pageSize,
                            Duration reconciliationWithin) {

    OperationsProperties {
        Objects.requireNonNull(gatewayUri, "gatewayUri");
        Objects.requireNonNull(tokenRegistration, "tokenRegistration");
        Objects.requireNonNull(requestTimeout, "requestTimeout");
        Objects.requireNonNull(reconciliationWithin, "reconciliationWithin");
        if (pageSize <= 0) {
            throw new IllegalArgumentException("corebank.itgc.operations.page-size must be positive");
        }
    }
}
