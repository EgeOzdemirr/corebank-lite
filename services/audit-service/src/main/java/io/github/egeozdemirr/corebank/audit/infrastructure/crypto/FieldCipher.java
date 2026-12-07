package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import com.google.crypto.tink.Aead;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Objects;
import java.util.UUID;

/**
 * Encrypts personal data for storage with AES-256-GCM (ADR-0014). The ciphertext starts with the id of the key that
 * encrypted it, so older keys keep decrypting after a new primary key is added, and it is bound to its column and row.
 */
public final class FieldCipher {

    private final Aead aead;

    FieldCipher(Aead aead) {
        this.aead = Objects.requireNonNull(aead, "aead");
    }

    public byte[] encrypt(String plaintext, ProtectedColumn column, UUID rowId) {
        Objects.requireNonNull(plaintext, "plaintext");
        try {
            return aead.encrypt(plaintext.getBytes(StandardCharsets.UTF_8), column.associatedData(rowId));
        } catch (GeneralSecurityException failure) {
            throw new FieldProtectionException("Cannot encrypt " + column + " of row " + rowId, failure);
        }
    }

    /** Reads a value back; nothing in the service reads messages yet, the audit viewer will (roadmap week 5). */
    public String decrypt(byte[] ciphertext, ProtectedColumn column, UUID rowId) {
        Objects.requireNonNull(ciphertext, "ciphertext");
        try {
            return new String(aead.decrypt(ciphertext, column.associatedData(rowId)), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException failure) {
            throw new FieldProtectionException("Cannot decrypt " + column + " of row " + rowId
                    + ": unknown key, or the value was changed or belongs to another row", failure);
        }
    }
}
