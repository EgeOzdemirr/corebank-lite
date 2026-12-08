package io.github.egeozdemirr.corebank.transfer.infrastructure.crypto;

import com.google.crypto.tink.KeysetHandle;
import io.github.egeozdemirr.corebank.crypto.EnvironmentKeysets;
import io.github.egeozdemirr.corebank.crypto.KeySetting;

/**
 * Keys from the environment, for local runs and tests (ADR-0014), read and checked by the crypto library: a missing or
 * malformed key, or an HMAC key that is also an encryption key, stops the service at startup.
 */
public final class EnvironmentKeyMaterialSource implements KeyMaterialSource {

    private final KeysetHandle fieldEncryptionKeys;
    private final KeysetHandle idempotencyHmacKey;

    public EnvironmentKeyMaterialSource(CryptoProperties properties) {
        EnvironmentKeysets.EncryptionAndHashKeys keys = EnvironmentKeysets.encryptionAndHashKeys(
                new KeySetting(CryptoProperties.FIELD_KEYS, properties.fieldKeys()),
                new KeySetting(CryptoProperties.IDEMPOTENCY_HMAC_KEY, properties.idempotencyHmacKey()));
        this.fieldEncryptionKeys = keys.encryptionKeys();
        this.idempotencyHmacKey = keys.hashKey();
    }

    @Override
    public KeysetHandle fieldEncryptionKeys() {
        return fieldEncryptionKeys;
    }

    @Override
    public KeysetHandle idempotencyHmacKey() {
        return idempotencyHmacKey;
    }
}
