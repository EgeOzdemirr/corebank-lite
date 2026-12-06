package io.github.egeozdemirr.corebank.transfer.infrastructure.crypto;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Local key material (ADR-0014), from {@code TRANSFER_PII_KEYS} and {@code TRANSFER_IDEMPOTENCY_HMAC_KEY}.
 *
 * @param fieldKeys          comma-separated {@code id:base64} AES-256 keys; the first one encrypts, all of them decrypt
 * @param idempotencyHmacKey base64 HMAC-SHA256 key that names idempotency records and fingerprints requests
 */
@ConfigurationProperties("corebank.crypto")
public record CryptoProperties(String fieldKeys, String idempotencyHmacKey) {

    static final String FIELD_KEYS = "corebank.crypto.field-keys (TRANSFER_PII_KEYS)";
    static final String IDEMPOTENCY_HMAC_KEY = "corebank.crypto.idempotency-hmac-key (TRANSFER_IDEMPOTENCY_HMAC_KEY)";

    /** Keys must not reach logs or the actuator through a generated toString. */
    @Override
    public String toString() {
        return "CryptoProperties[keys redacted]";
    }
}
