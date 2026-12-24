package io.github.egeozdemirr.corebank.aml.support;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Signs access tokens shaped like the corebank realm's (ADR-0012) with a key only the tests know. Tests decode them
 * with the service's real validators.
 */
public final class TestTokens {

    /** Matches {@code corebank.security.token.issuer-uri} in the test properties. */
    public static final String ISSUER = "https://keycloak.test/realms/corebank";
    public static final String AUDIENCE = "aml-monitor";

    /** The login session Keycloak names in every person's token, and in no service account's. */
    private static final String LOGIN_SESSION = "sid";
    private static final int KEY_SIZE_BITS = 2048;
    private static final Duration LIFETIME = Duration.ofMinutes(5);
    private static final RSAKey SIGNING_KEY = generateKey();

    private TestTokens() {
    }

    public static RSAPublicKey publicKey() {
        try {
            return SIGNING_KEY.toRSAPublicKey();
        } catch (JOSEException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** A staff login holding the given realm roles. */
    public static String staff(String subject, String... roles) {
        return forSubject(subject).roles(roles).sign();
    }

    /** The token of a client's service account, which nobody logged in for. */
    public static String serviceAccount(String subject, String... roles) {
        return forSubject(subject).roles(roles).withoutLoginSession().sign();
    }

    public static Builder forSubject(String subject) {
        return new Builder(subject);
    }

    public static String bearer(String token) {
        return "Bearer " + token;
    }

    private static RSAKey generateKey() {
        try {
            return new RSAKeyGenerator(KEY_SIZE_BITS).keyID("test-signing-key").generate();
        } catch (JOSEException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** Builds one token; every field defaults to what a valid realm token carries. */
    public static final class Builder {

        private final JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder();

        private Builder(String subject) {
            Instant now = Instant.now();
            claims.subject(subject)
                    .issuer(ISSUER)
                    .audience(List.of(AUDIENCE))
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plus(LIFETIME)))
                    .claim(LOGIN_SESSION, UUID.randomUUID().toString())
                    .claim("realm_access", Map.of("roles", List.of()));
        }

        public Builder roles(String... roles) {
            claims.claim("realm_access", Map.of("roles", List.of(roles)));
            return this;
        }

        public Builder withoutLoginSession() {
            claims.claim(LOGIN_SESSION, null);
            return this;
        }

        public Builder audience(String audience) {
            claims.audience(List.of(audience));
            return this;
        }

        public String sign() {
            SignedJWT token = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(SIGNING_KEY.getKeyID()).build(), claims.build());
            try {
                token.sign(new RSASSASigner(SIGNING_KEY));
            } catch (JOSEException exception) {
                throw new IllegalStateException(exception);
            }
            return token.serialize();
        }
    }
}
