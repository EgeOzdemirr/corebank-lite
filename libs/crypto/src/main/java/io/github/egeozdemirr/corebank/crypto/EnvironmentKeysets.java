package io.github.egeozdemirr.corebank.crypto;

import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.aead.AesGcmKey;
import com.google.crypto.tink.aead.AesGcmParameters;
import com.google.crypto.tink.prf.HmacPrfKey;
import com.google.crypto.tink.prf.HmacPrfParameters;
import com.google.crypto.tink.util.SecretBytes;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Keysets from configured settings, for local runs and tests (ADR-0014); in production a KMS or HSM would unwrap
 * them instead. Every problem stops the service at startup with a message that names the setting and never the key:
 * an empty or malformed list, a duplicate id, a key that is not 256 bits, and a hash key that is also an encryption
 * key. Decoded key material is wiped as soon as the keysets are built.
 */
public final class EnvironmentKeysets {

    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BYTES = 16;
    /** A hash keyset has one key; its id never leaves the process. */
    private static final int HASH_KEY_ID = 1;
    /** Tink key ids are positive 32-bit integers; nine digits keep every accepted id in range. */
    private static final Pattern KEY_ID = Pattern.compile("[1-9]\\d{0,8}");

    private EnvironmentKeysets() {
    }

    /** AES-256-GCM keys from a comma-separated {@code id:base64} list; the first one is primary and encrypts. */
    public static KeysetHandle encryptionKeys(KeySetting setting) {
        List<NumberedKey> keys = parseKeyList(setting);
        try {
            return aesGcmKeyset(keys, setting);
        } finally {
            keys.forEach(NumberedKey::wipe);
        }
    }

    /**
     * Encryption keys as {@link #encryptionKeys(KeySetting)} and one HMAC-SHA256 key, which must differ from every
     * encryption key: a key shared between encryption and hashing would tie the two together.
     */
    public static EncryptionAndHashKeys encryptionAndHashKeys(KeySetting encryption, KeySetting hash) {
        List<NumberedKey> encryptionKeys = parseKeyList(encryption);
        byte[] hashKey = null;
        try {
            hashKey = KeyDecoder.decode(hash.value(), hash.name());
            requireSinglePurpose(hashKey, encryptionKeys, encryption, hash);
            return new EncryptionAndHashKeys(aesGcmKeyset(encryptionKeys, encryption), hmacKeyset(hashKey, hash));
        } finally {
            encryptionKeys.forEach(NumberedKey::wipe);
            if (hashKey != null) {
                Arrays.fill(hashKey, (byte) 0);
            }
        }
    }

    private static List<NumberedKey> parseKeyList(KeySetting setting) {
        String configured = setting.value();
        if (configured == null || configured.isBlank()) {
            throw new KeyConfigurationException(setting.name() + " is not set; expected comma-separated id:base64 "
                    + "entries, the first one encrypts." + KeyDecoder.GENERATE_HINT);
        }
        List<NumberedKey> keys = new ArrayList<>();
        String[] entries = configured.split(",", -1);
        boolean accepted = false;
        try {
            for (int position = 0; position < entries.length; position++) {
                keys.add(parseEntry(entries[position].trim(), setting.name() + " entry " + (position + 1)));
            }
            requireDistinctIds(keys, setting);
            accepted = true;
            return keys;
        } finally {
            // A refused list is not used, so the keys read before the problem are wiped right away.
            if (!accepted) {
                keys.forEach(NumberedKey::wipe);
            }
        }
    }

    private static void requireDistinctIds(List<NumberedKey> keys, KeySetting setting) {
        Set<Integer> ids = new HashSet<>();
        for (NumberedKey key : keys) {
            if (!ids.add(key.id())) {
                throw new KeyConfigurationException(setting.name() + ": key id " + key.id()
                        + " is used more than once");
            }
        }
    }

    private static NumberedKey parseEntry(String entry, String entryName) {
        int separator = entry.indexOf(':');
        if (separator < 0 || !KEY_ID.matcher(entry.substring(0, separator)).matches()) {
            throw new KeyConfigurationException(entryName + " is not id:base64 with a positive numeric id");
        }
        return new NumberedKey(Integer.parseInt(entry.substring(0, separator)), entry.substring(separator + 1),
                entryName);
    }

    private static void requireSinglePurpose(byte[] hashKey, List<NumberedKey> encryptionKeys, KeySetting encryption,
            KeySetting hash) {
        for (NumberedKey encryptionKey : encryptionKeys) {
            if (encryptionKey.hasMaterial(hashKey)) {
                throw new KeyConfigurationException(hash.name() + " must differ from every key of "
                        + encryption.name());
            }
        }
    }

    private static KeysetHandle aesGcmKeyset(List<NumberedKey> keys, KeySetting setting) {
        try {
            AesGcmParameters parameters = AesGcmParameters.builder()
                    .setKeySizeBytes(KeyDecoder.KEY_LENGTH_BYTES)
                    .setIvSizeBytes(GCM_IV_BYTES)
                    .setTagSizeBytes(GCM_TAG_BYTES)
                    // The ciphertext starts with the key id, so it is decrypted with the key that encrypted it.
                    .setVariant(AesGcmParameters.Variant.TINK)
                    .build();
            KeysetHandle.Builder keyset = KeysetHandle.newBuilder();
            for (int position = 0; position < keys.size(); position++) {
                NumberedKey key = keys.get(position);
                KeysetHandle.Builder.Entry entry = KeysetHandle.importKey(AesGcmKey.builder()
                        .setParameters(parameters)
                        .setKeyBytes(key.secretBytes())
                        .setIdRequirement(key.id())
                        .build());
                keyset.addEntry(position == 0 ? entry.makePrimary() : entry);
            }
            return keyset.build();
        } catch (GeneralSecurityException failure) {
            throw new KeyConfigurationException("Cannot build the keyset of " + setting.name(), failure);
        }
    }

    private static KeysetHandle hmacKeyset(byte[] key, KeySetting setting) {
        try {
            HmacPrfKey hashKey = HmacPrfKey.builder()
                    .setParameters(HmacPrfParameters.builder()
                            .setKeySizeBytes(KeyDecoder.KEY_LENGTH_BYTES)
                            .setHashType(HmacPrfParameters.HashType.SHA256)
                            .build())
                    .setKeyBytes(SecretBytes.copyFrom(key, InsecureSecretKeyAccess.get()))
                    .build();
            return KeysetHandle.newBuilder()
                    .addEntry(KeysetHandle.importKey(hashKey).withFixedId(HASH_KEY_ID).makePrimary())
                    .build();
        } catch (GeneralSecurityException failure) {
            throw new KeyConfigurationException("Cannot build the key of " + setting.name(), failure);
        }
    }

    /**
     * The two keysets of a service that both encrypts and hashes.
     *
     * @param encryptionKeys AES-256-GCM keys; the primary encrypts, every key decrypts
     * @param hashKey        the HMAC-SHA256 key
     */
    public record EncryptionAndHashKeys(KeysetHandle encryptionKeys, KeysetHandle hashKey) {
    }
}
