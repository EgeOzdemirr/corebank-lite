package io.github.egeozdemirr.corebank.openbanking.support;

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
 * Signs access tokens shaped like the corebank realm's (ADR-0012, ADR-0026) with a key only the tests know: a
 * customer's login with {@code customer_id}, and a third party's client credentials token with {@code OB_TPP} and its
 * client id in {@code azp}. Tests decode them with the service's real validators.
 */
public final class TestTokens {

    /** Matches {@code corebank.security.token.issuer-uri} in the test properties. */
    public static final String ISSUER = "https://keycloak.test/realms/corebank";
    public static final String AUDIENCE = "open-banking-service";

    public static final UUID CUSTOMER = UUID.fromString("c1000000-0000-4000-8000-000000000001");
    public static final UUID OTHER_CUSTOMER = UUID.fromString("c1000000-0000-4000-8000-000000000002");
    public static final String TPP = "synthetic-tpp";
    public static final String OTHER_TPP = "other-tpp";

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

    public static String customer(UUID customerId) {
        return forSubject("user-" + customerId).customerId(customerId.toString()).sign();
    }

    /** A third party's service account token, as Keycloak issues it to the client {@code clientId}. */
    public static String tpp(String clientId) {
        return forSubject(UUID.randomUUID().toString()).roles("OB_TPP").authorizedParty(clientId).sign();
    }

    /** A staff login: valid, but neither a customer nor a third party. */
    public static String staff() {
        return forSubject("staff-1").roles("TRANSFER_APPROVE").sign();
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
                    .claim("realm_access", Map.of("roles", List.of()));
        }

        public Builder roles(String... roles) {
            claims.claim("realm_access", Map.of("roles", List.of(roles)));
            return this;
        }

        public Builder customerId(String customerId) {
            claims.claim("customer_id", customerId);
            return this;
        }

        public Builder authorizedParty(String clientId) {
            claims.claim("azp", clientId);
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
