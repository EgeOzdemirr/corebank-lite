package io.github.egeozdemirr.corebank.aml.infrastructure.crypto;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Local key material (ADR-0014, ADR-0030), from {@code AML_PII_KEYS} and {@code AML_IBAN_INDEX_KEY}.
 *
 * @param fieldKeys     comma-separated {@code id:base64} AES-256 keys; the first one encrypts, all of them decrypt
 * @param ibanIndexKey  the HMAC-SHA256 key of the IBANs' keyed hash, different from every field key
 */
@ConfigurationProperties("corebank.crypto")
public record CryptoProperties(String fieldKeys, String ibanIndexKey) {

    static final String FIELD_KEYS = "corebank.crypto.field-keys (AML_PII_KEYS)";
    static final String IBAN_INDEX_KEY = "corebank.crypto.iban-index-key (AML_IBAN_INDEX_KEY)";

    /** Keys must not reach logs or the actuator through a generated toString. */
    @Override
    public String toString() {
        return "CryptoProperties[keys redacted]";
    }
}
