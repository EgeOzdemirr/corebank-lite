package io.github.egeozdemirr.corebank.transfer.infrastructure.crypto;

import com.google.crypto.tink.Aead;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Objects;
import java.util.UUID;

/**
 * Encrypts personal data for storage with AES-256-GCM (ADR-0014). The ciphertext starts with the id of the key that
 * encrypted it, so older keys keep decrypting after a new primary key is added, and it is bound to its column and row
 * (for a Redis record: its key).
 */
public final class FieldCipher {

    private final Aead aead;

    FieldCipher(Aead aead) {
        this.aead = Objects.requireNonNull(aead, "aead");
    }

    public byte[] encrypt(String plaintext, ProtectedColumn column, UUID rowId) {
        return encrypt(plaintext, column, Objects.requireNonNull(rowId, "rowId").toString());
    }

    public String decrypt(byte[] ciphertext, ProtectedColumn column, UUID rowId) {
        return decrypt(ciphertext, column, Objects.requireNonNull(rowId, "rowId").toString());
    }

    /** As {@link #encrypt(String, ProtectedColumn, UUID)} for a record whose identity is a key, not a UUID. */
    public byte[] encrypt(String plaintext, ProtectedColumn column, String rowKey) {
        Objects.requireNonNull(plaintext, "plaintext");
        try {
            return aead.encrypt(plaintext.getBytes(StandardCharsets.UTF_8), column.associatedData(rowKey));
        } catch (GeneralSecurityException failure) {
            throw new FieldProtectionException("Cannot encrypt " + column + " of row " + rowKey, failure);
        }
    }

    public String decrypt(byte[] ciphertext, ProtectedColumn column, String rowKey) {
        Objects.requireNonNull(ciphertext, "ciphertext");
        try {
            return new String(aead.decrypt(ciphertext, column.associatedData(rowKey)), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException failure) {
            throw new FieldProtectionException("Cannot decrypt " + column + " of row " + rowKey
                    + ": unknown key, or the value was changed or belongs to another row", failure);
        }
    }
}
