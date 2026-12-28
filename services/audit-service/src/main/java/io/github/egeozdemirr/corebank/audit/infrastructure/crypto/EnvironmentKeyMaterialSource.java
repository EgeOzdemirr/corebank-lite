package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import com.google.crypto.tink.KeysetHandle;
import io.github.egeozdemirr.corebank.crypto.EnvironmentKeysets;
import io.github.egeozdemirr.corebank.crypto.KeySetting;

/**
 * Keys from the environment, for local runs and tests (ADR-0014), read and checked by the crypto library: a missing or
 * malformed key, or an index key that is also a payload key, stops the service at startup.
 */
public final class EnvironmentKeyMaterialSource implements KeyMaterialSource {

    private final KeysetHandle payloadEncryptionKeys;
    private final KeysetHandle subjectIndexKey;

    public EnvironmentKeyMaterialSource(CryptoProperties properties) {
        EnvironmentKeysets.EncryptionAndHashKeys keys = EnvironmentKeysets.encryptionAndHashKeys(
                new KeySetting(CryptoProperties.PAYLOAD_KEYS, properties.payloadKeys()),
                new KeySetting(CryptoProperties.SUBJECT_INDEX_KEY, properties.subjectIndexKey()));
        this.payloadEncryptionKeys = keys.encryptionKeys();
        this.subjectIndexKey = keys.hashKey();
    }

    @Override
    public KeysetHandle payloadEncryptionKeys() {
        return payloadEncryptionKeys;
    }

    @Override
    public KeysetHandle subjectIndexKey() {
        return subjectIndexKey;
    }
}
