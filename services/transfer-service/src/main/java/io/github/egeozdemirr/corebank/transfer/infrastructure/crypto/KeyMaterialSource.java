package io.github.egeozdemirr.corebank.transfer.infrastructure.crypto;

import com.google.crypto.tink.KeysetHandle;

/**
 * Where this service's keys come from (ADR-0014). Locally they are read from the environment
 * ({@link EnvironmentKeyMaterialSource}); in production an implementation would unwrap keysets with a KMS or HSM key
 * (envelope encryption) and nothing else would change.
 */
public interface KeyMaterialSource {

    /** AES-256-GCM keys for personal data; the primary key encrypts, every key decrypts. */
    KeysetHandle fieldEncryptionKeys();

    /** The HMAC-SHA256 key of the idempotency store's record names and request fingerprints. */
    KeysetHandle idempotencyHmacKey();
}
