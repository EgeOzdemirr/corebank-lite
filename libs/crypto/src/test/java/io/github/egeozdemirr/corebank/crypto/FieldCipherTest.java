package io.github.egeozdemirr.corebank.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.crypto.tink.Aead;
import com.google.crypto.tink.aead.AeadConfig2026;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FieldCipherTest {

    /** Tink's output prefix: a version byte followed by the big-endian key id. */
    private static final int TINK_PREFIX_VERSION = 1;
    /** Synthetic, like every name in this repository. */
    private static final String HOLDER_NAME = "Ayşe Sentetik";

    private static final String KEY_ONE = TestKeys.newKey();
    private static final String KEY_TWO = TestKeys.newKey();

    private final UUID row = UUID.randomUUID();

    @Test
    void encryptedValue_decryptsToTheOriginalAndDoesNotContainIt() {
        FieldCipher cipher = TestKeys.cipher("1:" + KEY_ONE);

        byte[] ciphertext = cipher.encrypt(HOLDER_NAME, TestColumn.HOLDER_NAME, row);

        assertThat(new String(ciphertext, StandardCharsets.ISO_8859_1)).doesNotContain(HOLDER_NAME);
        assertThat(cipher.decrypt(ciphertext, TestColumn.HOLDER_NAME, row)).isEqualTo(HOLDER_NAME);
    }

    @Test
    void recordWithAKeyInsteadOfAUuid_decryptsOnlyUnderThatKey() {
        FieldCipher cipher = TestKeys.cipher("1:" + KEY_ONE);

        byte[] ciphertext = cipher.encrypt(HOLDER_NAME, TestColumn.HOLDER_NAME, "record-1");

        assertThat(cipher.decrypt(ciphertext, TestColumn.HOLDER_NAME, "record-1")).isEqualTo(HOLDER_NAME);
        assertThatThrownBy(() -> cipher.decrypt(ciphertext, TestColumn.HOLDER_NAME, "record-2"))
                .isInstanceOf(FieldProtectionException.class);
    }

    /**
     * Every ciphertext already stored was written with the associated data {@code table.column:row}; a library that
     * bound it differently could not read any of them.
     */
    @Test
    void associatedData_keepsTheFormatOfEveryStoredCiphertext() throws GeneralSecurityException {
        String keys = "1:" + KEY_ONE;
        Aead aead = EnvironmentKeysets.encryptionKeys(new KeySetting("test keys", keys))
                .getPrimitive(AeadConfig2026.get(), Aead.class);
        byte[] storedEarlier = aead.encrypt(HOLDER_NAME.getBytes(StandardCharsets.UTF_8),
                ("account.holder_name:" + row).getBytes(StandardCharsets.UTF_8));

        assertThat(TestKeys.cipher(keys).decrypt(storedEarlier, TestColumn.HOLDER_NAME, row)).isEqualTo(HOLDER_NAME);
    }

    @Test
    void sameValueTwice_givesDifferentCiphertexts() {
        FieldCipher cipher = TestKeys.cipher("1:" + KEY_ONE);

        assertThat(cipher.encrypt(HOLDER_NAME, TestColumn.HOLDER_NAME, row))
                .isNotEqualTo(cipher.encrypt(HOLDER_NAME, TestColumn.HOLDER_NAME, row));
    }

    @Test
    void ciphertextOfAnotherRow_doesNotDecrypt() {
        FieldCipher cipher = TestKeys.cipher("1:" + KEY_ONE);
        byte[] ciphertext = cipher.encrypt(HOLDER_NAME, TestColumn.HOLDER_NAME, row);
        UUID otherRow = UUID.randomUUID();

        assertThatThrownBy(() -> cipher.decrypt(ciphertext, TestColumn.HOLDER_NAME, otherRow))
                .isInstanceOf(FieldProtectionException.class)
                .hasMessageContaining("account.holder_name of row " + otherRow)
                .hasMessageNotContaining(HOLDER_NAME);
    }

    @Test
    void ciphertextOfAnotherColumn_doesNotDecrypt() {
        FieldCipher cipher = TestKeys.cipher("1:" + KEY_ONE);
        byte[] ciphertext = cipher.encrypt(HOLDER_NAME, TestColumn.HOLDER_TCKN, row);

        assertThatThrownBy(() -> cipher.decrypt(ciphertext, TestColumn.HOLDER_NAME, row))
                .isInstanceOf(FieldProtectionException.class);
    }

    @Test
    void alteredCiphertext_doesNotDecrypt() {
        FieldCipher cipher = TestKeys.cipher("1:" + KEY_ONE);
        byte[] ciphertext = cipher.encrypt(HOLDER_NAME, TestColumn.HOLDER_NAME, row);
        ciphertext[ciphertext.length - 1] ^= 1;

        assertThatThrownBy(() -> cipher.decrypt(ciphertext, TestColumn.HOLDER_NAME, row))
                .isInstanceOf(FieldProtectionException.class);
    }

    @Test
    void newPrimaryKey_encryptsWhileTheOldKeyStillDecrypts() {
        byte[] underKeyOne = TestKeys.cipher("1:" + KEY_ONE).encrypt(HOLDER_NAME, TestColumn.HOLDER_NAME, row);
        FieldCipher rotated = TestKeys.cipher("2:" + KEY_TWO + ",1:" + KEY_ONE);

        byte[] underKeyTwo = rotated.encrypt(HOLDER_NAME, TestColumn.HOLDER_NAME, row);

        assertThat(keyIdOf(underKeyOne)).isEqualTo(1);
        assertThat(keyIdOf(underKeyTwo)).isEqualTo(2);
        assertThat(rotated.decrypt(underKeyOne, TestColumn.HOLDER_NAME, row)).isEqualTo(HOLDER_NAME);
        assertThat(rotated.decrypt(underKeyTwo, TestColumn.HOLDER_NAME, row)).isEqualTo(HOLDER_NAME);
    }

    /** Removing a key makes what it encrypted unreadable (crypto-shredding, ADR-0014). */
    @Test
    void removedKey_canNoLongerDecryptWhatItEncrypted() {
        byte[] underKeyOne = TestKeys.cipher("1:" + KEY_ONE).encrypt(HOLDER_NAME, TestColumn.HOLDER_NAME, row);
        FieldCipher withoutKeyOne = TestKeys.cipher("2:" + KEY_TWO);

        assertThatThrownBy(() -> withoutKeyOne.decrypt(underKeyOne, TestColumn.HOLDER_NAME, row))
                .isInstanceOf(FieldProtectionException.class);
    }

    @Test
    void sameKeyIdWithOtherMaterial_doesNotDecrypt() {
        byte[] ciphertext = TestKeys.cipher("1:" + KEY_ONE).encrypt(HOLDER_NAME, TestColumn.HOLDER_NAME, row);

        assertThatThrownBy(() -> TestKeys.cipher("1:" + KEY_TWO).decrypt(ciphertext, TestColumn.HOLDER_NAME, row))
                .isInstanceOf(FieldProtectionException.class);
    }

    @Test
    void hashKeyset_cannotEncrypt() {
        KeySetting encryption = new KeySetting("encryption keys", "1:" + KEY_ONE);
        KeySetting hash = new KeySetting("hash key", KEY_TWO);

        assertThatThrownBy(() -> FieldCipher.fromKeyset(
                EnvironmentKeysets.encryptionAndHashKeys(encryption, hash).hashKey(), "hash key"))
                .isInstanceOf(KeyConfigurationException.class)
                .hasMessage("hash key cannot encrypt");
    }

    private static int keyIdOf(byte[] ciphertext) {
        assertThat(ciphertext[0]).isEqualTo((byte) TINK_PREFIX_VERSION);
        return ByteBuffer.wrap(ciphertext, 1, Integer.BYTES).getInt();
    }
}
