package io.github.egeozdemirr.corebank.openbanking.infrastructure.crypto;

import com.google.crypto.tink.KeysetHandle;
import io.github.egeozdemirr.corebank.crypto.EnvironmentKeysets;
import io.github.egeozdemirr.corebank.crypto.KeySetting;

/**
 * Keys from the environment, for local runs and tests (ADR-0014), read and checked by the crypto library: a missing or
 * malformed key stops the service at startup.
 */
public final class EnvironmentKeyMaterialSource implements KeyMaterialSource {

    private final KeysetHandle fieldEncryptionKeys;

    public EnvironmentKeyMaterialSource(CryptoProperties properties) {
        this.fieldEncryptionKeys = EnvironmentKeysets.encryptionKeys(
                new KeySetting(CryptoProperties.FIELD_KEYS, properties.fieldKeys()));
    }

    @Override
    public KeysetHandle fieldEncryptionKeys() {
        return fieldEncryptionKeys;
    }
}
