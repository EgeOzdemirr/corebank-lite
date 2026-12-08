package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import com.google.crypto.tink.KeysetHandle;
import io.github.egeozdemirr.corebank.crypto.EnvironmentKeysets;
import io.github.egeozdemirr.corebank.crypto.KeySetting;

/**
 * Keys from the environment, for local runs and tests (ADR-0014), read and checked by the crypto library: a missing or
 * malformed key stops the service at startup.
 */
public final class EnvironmentKeyMaterialSource implements KeyMaterialSource {

    private final KeysetHandle payloadEncryptionKeys;

    public EnvironmentKeyMaterialSource(CryptoProperties properties) {
        this.payloadEncryptionKeys = EnvironmentKeysets.encryptionKeys(
                new KeySetting(CryptoProperties.PAYLOAD_KEYS, properties.payloadKeys()));
    }

    @Override
    public KeysetHandle payloadEncryptionKeys() {
        return payloadEncryptionKeys;
    }
}
