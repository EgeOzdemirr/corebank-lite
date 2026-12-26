package io.github.egeozdemirr.corebank.evidence;

import io.github.egeozdemirr.corebank.crypto.EncryptedColumn;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import java.util.Objects;
import java.util.UUID;

/**
 * How a pack's key is stored: encrypted with the service's own keys (ADR-0014) and bound to its column and its pack, so
 * that a key copied to another pack or part opens nothing. Which table it is in, and when the row may be deleted, which
 * destroys the key, is the service's to say.
 */
public final class KeySafe {

    private final FieldCipher cipher;

    public KeySafe(FieldCipher cipher) {
        this.cipher = Objects.requireNonNull(cipher, "cipher");
    }

    public byte[] sealed(PackKey key, EncryptedColumn column, UUID packId) {
        return cipher.encrypt(key.hex(), column, packId);
    }

    public PackKey opened(byte[] sealed, EncryptedColumn column, UUID packId) {
        return new PackKey(cipher.decrypt(sealed, column, packId));
    }
}
