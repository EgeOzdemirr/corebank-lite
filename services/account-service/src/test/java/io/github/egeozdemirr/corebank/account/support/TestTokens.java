package io.github.egeozdemirr.corebank.account.support;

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
    public static final String AUDIENCE = "account-service";

    public static final String CUSTOMER_USER = "a1000000-0000-4000-8000-000000000001";
    public static final String CHECKER_USER = "a1000000-0000-4000-8000-000000000003";
    public static final String ACCOUNT_ADMIN_USER = "a1000000-0000-4000-8000-000000000006";
    /** transfer-service's service account in the realm export. */
    public static final String SERVICE_ACCOUNT_USER = "a1000000-0000-4000-8000-000000000101";
    /** The service account of the realm's open-banking-service client. */
    public static final String OPEN_BANKING_SERVICE_ACCOUNT_USER = "a1000000-0000-4000-8000-000000000102";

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

    /** A token of a staff member holding {@code ACCOUNT_ADMIN}. */
    public static String accountAdministrator() {
        return forUser(ACCOUNT_ADMIN_USER).roles("ACCOUNT_ADMIN").sign();
    }

    /** A customer login: no role this service checks, but the {@code customer_id} claim. */
    public static String customer(UUID customerId) {
        return forUser(CUSTOMER_USER).roles("TRANSFER_CREATE").customerId(customerId.toString()).sign();
    }

    /** transfer-service's client credentials token: {@code LEDGER_POSTING}, which allows every gRPC method. */
    public static String serviceAccount() {
        return forUser(SERVICE_ACCOUNT_USER).roles("LEDGER_POSTING").sign();
    }

    /** open-banking-service's client credentials token: {@code ACCOUNT_LOOKUP}, the gRPC lookups only (ADR-0013). */
    public static String openBankingService() {
        return forUser(OPEN_BANKING_SERVICE_ACCOUNT_USER).roles("ACCOUNT_LOOKUP").sign();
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
