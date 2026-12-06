package io.github.egeozdemirr.corebank.account.infrastructure.crypto;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Local key material (ADR-0014), from {@code ACCOUNT_PII_KEYS} and {@code ACCOUNT_TCKN_INDEX_KEY}.
 *
 * @param fieldKeys    comma-separated {@code id:base64} AES-256 keys; the first one encrypts, all of them decrypt
 * @param tcknIndexKey base64 HMAC-SHA256 key of the TCKN blind index
 */
@ConfigurationProperties("corebank.crypto")
public record CryptoProperties(String fieldKeys, String tcknIndexKey) {

    static final String FIELD_KEYS = "corebank.crypto.field-keys (ACCOUNT_PII_KEYS)";
    static final String TCKN_INDEX_KEY = "corebank.crypto.tckn-index-key (ACCOUNT_TCKN_INDEX_KEY)";

    /** Keys must not reach logs or the actuator through a generated toString. */
    @Override
    public String toString() {
        return "CryptoProperties[keys redacted]";
    }
}
