package io.github.egeozdemirr.corebank.openbanking.infrastructure.crypto;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Local key material (ADR-0014), from {@code OPEN_BANKING_PII_KEYS}.
 *
 * @param fieldKeys comma-separated {@code id:base64} AES-256 keys; the first one encrypts, all of them decrypt
 */
@ConfigurationProperties("corebank.crypto")
public record CryptoProperties(String fieldKeys) {

    static final String FIELD_KEYS = "corebank.crypto.field-keys (OPEN_BANKING_PII_KEYS)";

    /** Keys must not reach logs or the actuator through a generated toString. */
    @Override
    public String toString() {
        return "CryptoProperties[keys redacted]";
    }
}
