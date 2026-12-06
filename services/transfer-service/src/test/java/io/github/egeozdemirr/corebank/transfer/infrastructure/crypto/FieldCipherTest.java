package io.github.egeozdemirr.corebank.transfer.infrastructure.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.support.TestKeys;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FieldCipherTest {

    /** Tink's output prefix: a version byte followed by the big-endian key id. */
    private static final int TINK_PREFIX_VERSION = 1;

    private static final String KEY_ONE = TestKeys.newKey();
    private static final String KEY_TWO = TestKeys.newKey();

    private final UUID row = UUID.randomUUID();
    private final String holderName = "Mehmet Demir";

    @Test
    void encryptedValue_decryptsToTheOriginalAndDoesNotContainIt() {
        FieldCipher cipher = CryptoFixtures.cipher("1:" + KEY_ONE);

        byte[] ciphertext = cipher.encrypt(holderName, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, row);

        assertThat(new String(ciphertext, StandardCharsets.ISO_8859_1)).doesNotContain(holderName);
        assertThat(cipher.decrypt(ciphertext, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, row)).isEqualTo(holderName);
    }

    @Test
    void sameValueTwice_givesDifferentCiphertexts() {
        FieldCipher cipher = CryptoFixtures.cipher("1:" + KEY_ONE);

        assertThat(cipher.encrypt(holderName, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, row))
                .isNotEqualTo(cipher.encrypt(holderName, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, row));
    }

    @Test
    void ciphertextOfAnotherRow_doesNotDecrypt() {
        FieldCipher cipher = CryptoFixtures.cipher("1:" + KEY_ONE);
        byte[] ciphertext = cipher.encrypt(holderName, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, row);
        UUID otherRow = UUID.randomUUID();

        assertThatThrownBy(() -> cipher.decrypt(ciphertext, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, otherRow))
                .isInstanceOf(FieldProtectionException.class)
                .hasMessageContaining("transfer.beneficiary_name of row " + otherRow)
                .hasMessageNotContaining(holderName);
    }

    @Test
    void ciphertextOfAnotherColumn_doesNotDecrypt() {
        FieldCipher cipher = CryptoFixtures.cipher("1:" + KEY_ONE);
        byte[] ciphertext = cipher.encrypt(TestTransfers.TARGET_IBAN, ProtectedColumn.TRANSFER_TARGET_IBAN, row);

        assertThatThrownBy(() -> cipher.decrypt(ciphertext, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, row))
                .isInstanceOf(FieldProtectionException.class);
    }

    /** An idempotency record is bound to its Redis key the same way a column value is bound to its row. */
    @Test
    void recordSealedUnderOneKey_doesNotDecryptUnderAnother() {
        FieldCipher cipher = CryptoFixtures.cipher("1:" + KEY_ONE);
        byte[] ciphertext = cipher.encrypt(holderName, ProtectedColumn.IDEMPOTENCY_RECORD, "idempotency:a");

        assertThat(cipher.decrypt(ciphertext, ProtectedColumn.IDEMPOTENCY_RECORD, "idempotency:a"))
                .isEqualTo(holderName);
        assertThatThrownBy(() -> cipher.decrypt(ciphertext, ProtectedColumn.IDEMPOTENCY_RECORD, "idempotency:b"))
                .isInstanceOf(FieldProtectionException.class)
                .hasMessageContaining("redis.idempotency_record of row idempotency:b")
                .hasMessageNotContaining(holderName);
    }

    @Test
    void alteredCiphertext_doesNotDecrypt() {
        FieldCipher cipher = CryptoFixtures.cipher("1:" + KEY_ONE);
        byte[] ciphertext = cipher.encrypt(holderName, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, row);
        ciphertext[ciphertext.length - 1] ^= 1;

        assertThatThrownBy(() -> cipher.decrypt(ciphertext, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, row))
                .isInstanceOf(FieldProtectionException.class);
    }

    @Test
    void newPrimaryKey_encryptsWhileTheOldKeyStillDecrypts() {
        byte[] underKeyOne = CryptoFixtures.cipher("1:" + KEY_ONE)
                .encrypt(holderName, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, row);
        FieldCipher rotated = CryptoFixtures.cipher("2:" + KEY_TWO + ",1:" + KEY_ONE);

        byte[] underKeyTwo = rotated.encrypt(holderName, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, row);

        assertThat(keyIdOf(underKeyOne)).isEqualTo(1);
        assertThat(keyIdOf(underKeyTwo)).isEqualTo(2);
        assertThat(rotated.decrypt(underKeyOne, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, row)).isEqualTo(holderName);
        assertThat(rotated.decrypt(underKeyTwo, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, row)).isEqualTo(holderName);
    }

    /** Removing a key makes what it encrypted unreadable (crypto-shredding, ADR-0014). */
    @Test
    void removedKey_canNoLongerDecryptWhatItEncrypted() {
        byte[] underKeyOne = CryptoFixtures.cipher("1:" + KEY_ONE)
                .encrypt(holderName, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, row);
        FieldCipher withoutKeyOne = CryptoFixtures.cipher("2:" + KEY_TWO);

        assertThatThrownBy(() -> withoutKeyOne.decrypt(underKeyOne, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, row))
                .isInstanceOf(FieldProtectionException.class);
    }

    @Test
    void sameKeyIdWithOtherMaterial_doesNotDecrypt() {
        byte[] ciphertext = CryptoFixtures.cipher("1:" + KEY_ONE)
                .encrypt(holderName, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, row);

        assertThatThrownBy(() -> CryptoFixtures.cipher("1:" + KEY_TWO)
                .decrypt(ciphertext, ProtectedColumn.TRANSFER_BENEFICIARY_NAME, row))
                .isInstanceOf(FieldProtectionException.class);
    }

    private static int keyIdOf(byte[] ciphertext) {
        assertThat(ciphertext[0]).isEqualTo((byte) TINK_PREFIX_VERSION);
        return ByteBuffer.wrap(ciphertext, 1, Integer.BYTES).getInt();
    }
}
