package io.github.egeozdemirr.corebank.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;

/** Besides a valid signature, a token must come from the realm, be current and name this service in {@code aud}. */
class TokenRulesTest {

    private static final String ISSUER = "http://keycloak.test/realms/corebank";
    private static final TokenProperties PROPERTIES = new TokenProperties(URI.create(ISSUER),
            URI.create(ISSUER + "/protocol/openid-connect/certs"), "account-service");
    private static final OAuth2TokenValidator<Jwt> RULES = TokenRules.validator(PROPERTIES);

    @Test
    void currentTokenOfTheRealmForThisService_isAccepted() {
        assertThat(RULES.validate(token(ISSUER, List.of("account-service", "gateway"), Instant.now())).hasErrors())
                .isFalse();
    }

    @Test
    void tokenForAnotherService_isRefused() {
        assertThat(RULES.validate(token(ISSUER, List.of("transfer-service"), Instant.now())).hasErrors()).isTrue();
    }

    @Test
    void tokenOfAnotherIssuer_isRefused() {
        assertThat(RULES.validate(token("http://elsewhere.test/realms/corebank", List.of("account-service"),
                Instant.now())).hasErrors()).isTrue();
    }

    @Test
    void expiredToken_isRefused() {
        Instant anHourAgo = Instant.now().minusSeconds(3600);

        assertThat(RULES.validate(token(ISSUER, List.of("account-service"), anHourAgo)).hasErrors()).isTrue();
    }

    private static Jwt token(String issuer, List<String> audience, Instant issuedAt) {
        return Jwt.withTokenValue("token").header("alg", "RS256").subject("user-1").issuer(issuer)
                .audience(audience).issuedAt(issuedAt).expiresAt(issuedAt.plusSeconds(300)).build();
    }
}
