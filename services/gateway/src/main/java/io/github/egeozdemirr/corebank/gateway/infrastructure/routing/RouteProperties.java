package io.github.egeozdemirr.corebank.gateway.infrastructure.routing;

import java.net.URI;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Where the gateway's routes lead (ADR-0015). */
@ConfigurationProperties("corebank.gateway.routes")
public record RouteProperties(URI accountService, URI transferService, URI auditService) {

    public RouteProperties {
        Objects.requireNonNull(accountService, "corebank.gateway.routes.account-service");
        Objects.requireNonNull(transferService, "corebank.gateway.routes.transfer-service");
        Objects.requireNonNull(auditService, "corebank.gateway.routes.audit-service");
    }
}
