package io.github.egeozdemirr.corebank.gateway.infrastructure.security;

import java.net.URI;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Which access tokens the gateway accepts (ADR-0012, ADR-0015).
 *
 * @param issuerUri the realm URL tokens must name in {@code iss}
 * @param jwkSetUri where the realm's signing keys are fetched; may differ from the issuer's host inside a network
 * @param audience  the name that must appear in {@code aud}: the gateway's own
 */
@ConfigurationProperties("corebank.security.token")
public record TokenProperties(URI issuerUri, URI jwkSetUri, String audience) {

    public TokenProperties {
        Objects.requireNonNull(issuerUri, "issuerUri");
        Objects.requireNonNull(jwkSetUri, "jwkSetUri");
        Objects.requireNonNull(audience, "audience");
    }
}
