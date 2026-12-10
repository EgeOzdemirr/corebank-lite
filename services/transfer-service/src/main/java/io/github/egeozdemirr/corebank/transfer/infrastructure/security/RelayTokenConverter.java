package io.github.egeozdemirr.corebank.transfer.infrastructure.security;

import io.github.egeozdemirr.corebank.security.RealmRoles;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Turns the service account token of a gRPC caller into an authentication named by the client it was issued to
 * ({@code azp}, ADR-0013), so a relayed payment records which service relayed it (ADR-0026). The realm roles become
 * authorities. A token without {@code azp} names no client and is refused like an invalid token.
 */
@Component
public class RelayTokenConverter implements Converter<Jwt, JwtAuthenticationToken> {

    static final String AUTHORIZED_PARTY_CLAIM = "azp";

    @Override
    public JwtAuthenticationToken convert(Jwt token) {
        String client = token.getClaimAsString(AUTHORIZED_PARTY_CLAIM);
        if (client == null || client.isBlank()) {
            throw new InvalidBearerTokenException("The token names no client");
        }
        return new JwtAuthenticationToken(token, RealmRoles.of(token), client);
    }
}
