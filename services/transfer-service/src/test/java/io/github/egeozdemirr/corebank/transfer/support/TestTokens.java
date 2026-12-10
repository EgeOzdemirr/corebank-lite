package io.github.egeozdemirr.corebank.transfer.support;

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
 * Signs access tokens shaped like the ones the corebank realm issues (ADR-0012), with a key only the tests know.
 * Tests decode them with the service's real validators, so issuer, audience and expiry are checked as in production.
 */
public final class TestTokens {

    /** Matches {@code corebank.security.token.issuer-uri} in the test properties. */
    public static final String ISSUER = "https://keycloak.test/realms/corebank";
    public static final String AUDIENCE = "transfer-service";

    /** The customer every test account belongs to unless a test says otherwise. */
    public static final UUID CUSTOMER = UUID.fromString("c1000000-0000-4000-8000-000000000001");
    public static final UUID OTHER_CUSTOMER = UUID.fromString("c1000000-0000-4000-8000-000000000002");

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

    /** A customer login of {@link #CUSTOMER} that creates transfers, as the realm's customers group grants. */
    public static String maker(String user) {
        return forUser(user).roles("TRANSFER_CREATE").customerId(CUSTOMER.toString()).sign();
    }

    /** A staff login that approves and rejects transfers. */
    public static String checker(String user) {
        return forUser(user).roles("TRANSFER_APPROVE").sign();
    }

    /** A staff login that asks for reversals and decides nothing. */
    public static String reverser(String user) {
        return forUser(user).roles("TRANSFER_REVERSE").sign();
    }

    /** The client id of open-banking-service's service account, which relays payments (ADR-0026). */
    public static final String RELAY_CLIENT = "open-banking-service";

    /** The service account token of {@code client}, as Keycloak issues it for client credentials. */
    public static Builder forServiceAccount(String client) {
        return new Builder(UUID.randomUUID().toString()).authorizedParty(client);
    }

    /** open-banking-service's service account with the one role it holds here. */
    public static String relay() {
        return forServiceAccount(RELAY_CLIENT).roles("PAYMENT_INITIATION").sign();
    }

    public static Builder forUser(String subject) {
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
        private RSAKey key = SIGNING_KEY;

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

        /** The {@code azp} claim: the client the token was issued to. */
        public Builder authorizedParty(String client) {
            claims.claim("azp", client);
            return this;
        }

        public Builder audience(String audience) {
            claims.audience(List.of(audience));
            return this;
        }

        public Builder issuer(String issuer) {
            claims.issuer(issuer);
            return this;
        }

        public Builder expiredAt(Instant expiry) {
            claims.issueTime(Date.from(expiry.minus(LIFETIME))).expirationTime(Date.from(expiry));
            return this;
        }

        /** Signs with a key the service does not trust. */
        public Builder signedByStranger() {
            key = generateKey();
            return this;
        }

        public String sign() {
            SignedJWT token = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims.build());
            try {
                token.sign(new RSASSASigner(key));
            } catch (JOSEException exception) {
                throw new IllegalStateException(exception);
            }
            return token.serialize();
        }
    }
}
