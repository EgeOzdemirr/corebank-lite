package io.github.egeozdemirr.corebank.transfer.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** A gRPC caller is the client its token was issued to (ADR-0013, ADR-0026). */
class RelayTokenConverterTest {

    private static final String RELAY = "open-banking-service";

    private final RelayTokenConverter converter = new RelayTokenConverter();

    @Test
    void caller_isNamedByTheAuthorizedParty_withTheRealmRolesAsAuthorities() {
        JwtAuthenticationToken authentication = converter.convert(token(Map.of(
                RelayTokenConverter.AUTHORIZED_PARTY_CLAIM, RELAY,
                "realm_access", Map.of("roles", List.of("PAYMENT_INITIATION", "ACCOUNT_LOOKUP")))));

        assertThat(authentication.getName()).isEqualTo(RELAY);
        assertThat(authentication.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .contains("PAYMENT_INITIATION", "ACCOUNT_LOOKUP");
    }

    @Test
    void tokenNamingNoClient_isRefused() {
        Jwt withoutClient = token(Map.of("realm_access", Map.of("roles", List.of("PAYMENT_INITIATION"))));
        Jwt blankClient = token(Map.of(RelayTokenConverter.AUTHORIZED_PARTY_CLAIM, " "));

        assertThatThrownBy(() -> converter.convert(withoutClient)).isInstanceOf(InvalidBearerTokenException.class);
        assertThatThrownBy(() -> converter.convert(blankClient)).isInstanceOf(InvalidBearerTokenException.class);
    }

    private static Jwt token(Map<String, Object> claims) {
        Jwt.Builder builder = Jwt.withTokenValue("token").header("alg", "RS256").subject("service-account")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60));
        claims.forEach(builder::claim);
        return builder.build();
    }
}
