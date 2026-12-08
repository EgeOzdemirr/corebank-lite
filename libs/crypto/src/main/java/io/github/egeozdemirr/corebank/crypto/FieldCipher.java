package io.github.egeozdemirr.corebank.crypto;

import com.google.crypto.tink.Aead;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.aead.AeadConfig2026;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Objects;
import java.util.UUID;

/**
 * Encrypts personal data for storage with AES-256-GCM (ADR-0014). The ciphertext starts with the id of the key that
 * encrypted it, so older keys keep decrypting after a new primary key is added, and it is bound to its column and row
 * (for a record outside the database: its key).
 */
public final class FieldCipher {

    private final Aead aead;

    private FieldCipher(Aead aead) {
        this.aead = aead;
    }

    /**
     * A cipher with these keys; the primary key encrypts, every key decrypts.
     *
     * @param keysName the setting the keys come from, for the message if they cannot encrypt
     */
    public static FieldCipher fromKeyset(KeysetHandle keys, String keysName) {
        Objects.requireNonNull(keys, "keys");
        try {
            return new FieldCipher(keys.getPrimitive(AeadConfig2026.get(), Aead.class));
        } catch (GeneralSecurityException failure) {
            throw new KeyConfigurationException(keysName + " cannot encrypt", failure);
        }
    }

    public byte[] encrypt(String plaintext, EncryptedColumn column, UUID rowId) {
        return encrypt(plaintext, column, Objects.requireNonNull(rowId, "rowId").toString());
    }

    public String decrypt(byte[] ciphertext, EncryptedColumn column, UUID rowId) {
        return decrypt(ciphertext, column, Objects.requireNonNull(rowId, "rowId").toString());
    }

    /** As {@link #encrypt(String, EncryptedColumn, UUID)} for a record whose identity is a key, not a UUID. */
    public byte[] encrypt(String plaintext, EncryptedColumn column, String rowKey) {
        Objects.requireNonNull(plaintext, "plaintext");
        try {
            return aead.encrypt(plaintext.getBytes(StandardCharsets.UTF_8), associatedData(column, rowKey));
        } catch (GeneralSecurityException failure) {
            throw new FieldProtectionException("Cannot encrypt " + name(column) + " of row " + rowKey, failure);
        }
    }

    public String decrypt(byte[] ciphertext, EncryptedColumn column, String rowKey) {
        Objects.requireNonNull(ciphertext, "ciphertext");
        try {
            return new String(aead.decrypt(ciphertext, associatedData(column, rowKey)), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException failure) {
            throw new FieldProtectionException("Cannot decrypt " + name(column) + " of row " + rowKey
                    + ": unknown key, or the value was changed or belongs to another row", failure);
        }
    }

    /**
     * Binds a ciphertext to its column and row. The format {@code table.column:row} is what every stored ciphertext
     * was written with; changing it would make all of them unreadable.
     */
    static byte[] associatedData(EncryptedColumn column, String rowKey) {
        Objects.requireNonNull(rowKey, "rowKey");
        return (name(column) + ":" + rowKey).getBytes(StandardCharsets.UTF_8);
    }

    private static String name(EncryptedColumn column) {
        return column.table() + "." + column.column();
    }
}
