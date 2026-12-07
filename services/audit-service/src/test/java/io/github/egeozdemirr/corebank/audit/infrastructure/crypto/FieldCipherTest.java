package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import io.github.egeozdemirr.corebank.audit.support.TestKeys;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FieldCipherTest {

    /** Tink's output prefix: a version byte followed by the big-endian key id. */
    private static final int TINK_PREFIX_VERSION = 1;

    private static final String KEY_ONE = TestKeys.newKey();
    private static final String KEY_TWO = TestKeys.newKey();
    private static final ProtectedColumn PAYLOAD = ProtectedColumn.AUDIT_RECORD_PAYLOAD;

    private final UUID eventId = UUID.randomUUID();
    private final String message = TestEvents.message(eventId, EventCatalog.TRANSFER_POSTED_V1);

    @Test
    void encryptedMessage_decryptsToTheOriginalAndDoesNotContainIt() {
        FieldCipher cipher = CryptoFixtures.cipher("1:" + KEY_ONE);

        byte[] ciphertext = cipher.encrypt(message, PAYLOAD, eventId);

        assertThat(new String(ciphertext, StandardCharsets.ISO_8859_1))
                .doesNotContain(TestEvents.PERSONAL_DATA_MARKER);
        assertThat(cipher.decrypt(ciphertext, PAYLOAD, eventId)).isEqualTo(message);
    }

    @Test
    void sameMessageTwice_givesDifferentCiphertexts() {
        FieldCipher cipher = CryptoFixtures.cipher("1:" + KEY_ONE);

        assertThat(cipher.encrypt(message, PAYLOAD, eventId)).isNotEqualTo(cipher.encrypt(message, PAYLOAD, eventId));
    }

    /** A message copied into another record cannot be read as that record's message. */
    @Test
    void ciphertextOfAnotherEvent_doesNotDecrypt() {
        FieldCipher cipher = CryptoFixtures.cipher("1:" + KEY_ONE);
        byte[] ciphertext = cipher.encrypt(message, PAYLOAD, eventId);
        UUID otherEvent = UUID.randomUUID();

        assertThatThrownBy(() -> cipher.decrypt(ciphertext, PAYLOAD, otherEvent))
                .isInstanceOf(FieldProtectionException.class)
                .hasMessageContaining("audit_record.payload of row " + otherEvent)
                .hasMessageNotContaining(TestEvents.PERSONAL_DATA_MARKER);
    }

    @Test
    void alteredCiphertext_doesNotDecrypt() {
        FieldCipher cipher = CryptoFixtures.cipher("1:" + KEY_ONE);
        byte[] ciphertext = cipher.encrypt(message, PAYLOAD, eventId);
        ciphertext[ciphertext.length - 1] ^= 1;

        assertThatThrownBy(() -> cipher.decrypt(ciphertext, PAYLOAD, eventId))
                .isInstanceOf(FieldProtectionException.class);
    }

    @Test
    void newPrimaryKey_encryptsWhileTheOldKeyStillDecrypts() {
        byte[] underKeyOne = CryptoFixtures.cipher("1:" + KEY_ONE).encrypt(message, PAYLOAD, eventId);
        FieldCipher rotated = CryptoFixtures.cipher("2:" + KEY_TWO + ",1:" + KEY_ONE);

        byte[] underKeyTwo = rotated.encrypt(message, PAYLOAD, eventId);

        assertThat(keyIdOf(underKeyOne)).isEqualTo(1);
        assertThat(keyIdOf(underKeyTwo)).isEqualTo(2);
        assertThat(rotated.decrypt(underKeyOne, PAYLOAD, eventId)).isEqualTo(message);
        assertThat(rotated.decrypt(underKeyTwo, PAYLOAD, eventId)).isEqualTo(message);
    }

    /** Removing a key makes what it encrypted unreadable (crypto-shredding, ADR-0014). */
    @Test
    void removedKey_canNoLongerDecryptWhatItEncrypted() {
        byte[] underKeyOne = CryptoFixtures.cipher("1:" + KEY_ONE).encrypt(message, PAYLOAD, eventId);
        FieldCipher withoutKeyOne = CryptoFixtures.cipher("2:" + KEY_TWO);

        assertThatThrownBy(() -> withoutKeyOne.decrypt(underKeyOne, PAYLOAD, eventId))
                .isInstanceOf(FieldProtectionException.class);
    }

    @Test
    void sameKeyIdWithOtherMaterial_doesNotDecrypt() {
        byte[] ciphertext = CryptoFixtures.cipher("1:" + KEY_ONE).encrypt(message, PAYLOAD, eventId);

        assertThatThrownBy(() -> CryptoFixtures.cipher("1:" + KEY_TWO).decrypt(ciphertext, PAYLOAD, eventId))
                .isInstanceOf(FieldProtectionException.class);
    }

    @Test
    void payloadEncryptor_bindsTheMessageToItsEvent() {
        FieldCipher cipher = CryptoFixtures.cipher("1:" + KEY_ONE);

        EncryptedPayload payload = new FieldCipherPayloadEncryptor(cipher).encrypt(eventId, message);

        assertThat(cipher.decrypt(payload.ciphertext(), PAYLOAD, eventId)).isEqualTo(message);
        assertThatThrownBy(() -> cipher.decrypt(payload.ciphertext(), PAYLOAD, UUID.randomUUID()))
                .isInstanceOf(FieldProtectionException.class);
    }

    private static int keyIdOf(byte[] ciphertext) {
        assertThat(ciphertext[0]).isEqualTo((byte) TINK_PREFIX_VERSION);
        return ByteBuffer.wrap(ciphertext, 1, Integer.BYTES).getInt();
    }
}
