package io.github.egeozdemirr.corebank.account.infrastructure.crypto;

import com.google.crypto.tink.KeysetHandle;
import io.github.egeozdemirr.corebank.crypto.EnvironmentKeysets;
import io.github.egeozdemirr.corebank.crypto.KeySetting;

/**
 * Keys from the environment, for local runs and tests (ADR-0014), read and checked by the crypto library: a missing or
 * malformed key, or an index key that is also an encryption key, stops the service at startup.
 */
public final class EnvironmentKeyMaterialSource implements KeyMaterialSource {

    private final KeysetHandle fieldEncryptionKeys;
    private final KeysetHandle tcknIndexKey;

    public EnvironmentKeyMaterialSource(CryptoProperties properties) {
        EnvironmentKeysets.EncryptionAndHashKeys keys = EnvironmentKeysets.encryptionAndHashKeys(
                new KeySetting(CryptoProperties.FIELD_KEYS, properties.fieldKeys()),
                new KeySetting(CryptoProperties.TCKN_INDEX_KEY, properties.tcknIndexKey()));
        this.fieldEncryptionKeys = keys.encryptionKeys();
        this.tcknIndexKey = keys.hashKey();
    }

    @Override
    public KeysetHandle fieldEncryptionKeys() {
        return fieldEncryptionKeys;
    }

    @Override
    public KeysetHandle tcknIndexKey() {
        return tcknIndexKey;
    }
}
