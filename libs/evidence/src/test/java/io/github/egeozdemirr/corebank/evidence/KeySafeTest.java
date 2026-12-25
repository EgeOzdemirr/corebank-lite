package io.github.egeozdemirr.corebank.evidence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.egeozdemirr.corebank.crypto.EncryptedColumn;
import io.github.egeozdemirr.corebank.crypto.EnvironmentKeysets;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.crypto.FieldProtectionException;
import io.github.egeozdemirr.corebank.crypto.KeySetting;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A pack's key and how it is stored. */
class KeySafeTest {

    private static final int KEY_BYTES = 32;
    private static final EncryptedColumn COLUMN = new Column("evidence_key", "encrypted_key");
    private static final EncryptedColumn OTHER_COLUMN = new Column("evidence_notes_key", "encrypted_key");

    private final FieldCipher cipher = newCipher();
    private final KeySafe safe = new KeySafe(cipher);
    private final PackKey key = PackKey.random();
    private final UUID packId = UUID.randomUUID();

    @Test
    void aSealedKey_opensForItsOwnPackAndColumnOnly() {
        byte[] sealed = safe.sealed(key, COLUMN, packId);

        assertThat(safe.opened(sealed, COLUMN, packId).hex()).isEqualTo(key.hex());
        assertThatExceptionOfType(FieldProtectionException.class)
                .isThrownBy(() -> safe.opened(sealed, COLUMN, UUID.randomUUID()));
        assertThatExceptionOfType(FieldProtectionException.class)
                .isThrownBy(() -> safe.opened(sealed, OTHER_COLUMN, packId));
    }

    /** Keys are stored for eight years: what is in the column is the key's digits, and stays that. */
    @Test
    void whatIsSealed_isTheKeysHexadecimalDigits() {
        assertThat(cipher.decrypt(safe.sealed(key, COLUMN, packId), COLUMN, packId)).isEqualTo(key.hex());
    }

    @Test
    void aKey_isRandom_hidesItself_andIsNothingButAKey() {
        assertThat(key.hex()).isNotEqualTo(PackKey.random().hex());
        assertThat(key.toString()).doesNotContain(key.hex());
        assertThatIllegalArgumentException().isThrownBy(() -> new PackKey("0F"));
    }

    private static FieldCipher newCipher() {
        byte[] bits = new byte[KEY_BYTES];
        new SecureRandom().nextBytes(bits);
        String setting = "TEST_KEYS";
        return FieldCipher.fromKeyset(EnvironmentKeysets.encryptionKeys(
                new KeySetting(setting, "1:" + Base64.getEncoder().encodeToString(bits))), setting);
    }

    private record Column(String table, String column) implements EncryptedColumn {
    }
}
