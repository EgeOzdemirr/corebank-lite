package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Local key material (ADR-0014, ADR-0039), from {@code AUDIT_PII_KEYS} and {@code AUDIT_SUBJECT_INDEX_KEY}.
 *
 * @param payloadKeys comma-separated {@code id:base64} AES-256 keys; the first one encrypts, all of them decrypt
 * @param subjectIndexKey base64 HMAC-SHA256 key of the subjects' keyed hashes, different from every payload key
 */
@ConfigurationProperties("corebank.crypto")
public record CryptoProperties(String payloadKeys, String subjectIndexKey) {

    static final String PAYLOAD_KEYS = "corebank.crypto.payload-keys (AUDIT_PII_KEYS)";
    static final String SUBJECT_INDEX_KEY = "corebank.crypto.subject-index-key (AUDIT_SUBJECT_INDEX_KEY)";

    /** Keys must not reach logs or the actuator through a generated toString. */
    @Override
    public String toString() {
        return "CryptoProperties[keys redacted]";
    }
}
