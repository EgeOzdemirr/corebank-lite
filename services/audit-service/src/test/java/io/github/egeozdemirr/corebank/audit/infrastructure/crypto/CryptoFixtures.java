package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import io.github.egeozdemirr.corebank.audit.application.port.PayloadEncryptor;
import io.github.egeozdemirr.corebank.audit.support.TestKeys;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;

/** Ciphers built the way {@link CryptoConfig} builds them, from keys chosen by the test. */
public final class CryptoFixtures {

    private CryptoFixtures() {
    }

    public static FieldCipher cipher(String payloadKeys) {
        return new CryptoConfig().fieldCipher(keys(payloadKeys));
    }

    public static StoredMessages storedMessages(String payloadKeys) {
        return new StoredMessages(cipher(payloadKeys));
    }

    public static PayloadEncryptor payloadEncryptor(String payloadKeys) {
        return new FieldCipherPayloadEncryptor(cipher(payloadKeys));
    }

    /** The tags of a service with this index key. */
    public static SubjectTags subjectTags(String subjectIndexKey) {
        KeyMaterialSource keys = new EnvironmentKeyMaterialSource(
                new CryptoProperties(TestKeys.PAYLOAD_KEYS, subjectIndexKey));
        return new SubjectTags(new CryptoConfig().subjectIndex(keys));
    }

    public static KeyMaterialSource keys(String payloadKeys) {
        return new EnvironmentKeyMaterialSource(new CryptoProperties(payloadKeys, TestKeys.SUBJECT_INDEX_KEY));
    }
}
