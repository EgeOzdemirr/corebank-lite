package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Local key material (ADR-0014), from {@code AUDIT_PII_KEYS}.
 *
 * @param payloadKeys comma-separated {@code id:base64} AES-256 keys; the first one encrypts, all of them decrypt
 */
@ConfigurationProperties("corebank.crypto")
public record CryptoProperties(String payloadKeys) {

    static final String PAYLOAD_KEYS = "corebank.crypto.payload-keys (AUDIT_PII_KEYS)";

    /** Keys must not reach logs or the actuator through a generated toString. */
    @Override
    public String toString() {
        return "CryptoProperties[keys redacted]";
    }
}
