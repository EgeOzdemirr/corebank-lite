package io.github.egeozdemirr.corebank.transfer.infrastructure.crypto;

import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.aead.AesGcmKey;
import com.google.crypto.tink.aead.AesGcmParameters;
import com.google.crypto.tink.prf.HmacPrfKey;
import com.google.crypto.tink.prf.HmacPrfParameters;
import com.google.crypto.tink.util.SecretBytes;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Keys from the environment, for local runs and tests (ADR-0014). Every problem stops the service at startup with a
 * message that names the setting and never the key: an empty or malformed list, a duplicate id, a key that is not
 * 256 bits, and an HMAC key that is also an encryption key.
 */
public final class EnvironmentKeyMaterialSource implements KeyMaterialSource {

    /** AES-256 and HMAC-SHA256 keys. */
    static final int KEY_LENGTH_BYTES = 32;
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BYTES = 16;
    /** The HMAC keyset has one key; its id never leaves the process. */
    private static final int HMAC_KEY_ID = 1;
    /** Tink key ids are positive 32-bit integers; nine digits keep every accepted id in range. */
    private static final Pattern KEY_ID = Pattern.compile("[1-9]\\d{0,8}");
    private static final String GENERATE_HINT = " Generate a key with `openssl rand -base64 32`.";

    private final KeysetHandle fieldEncryptionKeys;
    private final KeysetHandle idempotencyHmacKey;

    public EnvironmentKeyMaterialSource(CryptoProperties properties) {
        List<NumberedKey> fieldKeys = parseFieldKeys(properties.fieldKeys());
        byte[] hmacKey = decodeKey(properties.idempotencyHmacKey(), CryptoProperties.IDEMPOTENCY_HMAC_KEY);
        try {
            requireSinglePurpose(hmacKey, fieldKeys);
            this.fieldEncryptionKeys = aesGcmKeyset(fieldKeys);
            this.idempotencyHmacKey = hmacKeyset(hmacKey);
        } finally {
            Arrays.fill(hmacKey, (byte) 0);
            fieldKeys.forEach(key -> Arrays.fill(key.material(), (byte) 0));
        }
    }

    @Override
    public KeysetHandle fieldEncryptionKeys() {
        return fieldEncryptionKeys;
    }

    @Override
    public KeysetHandle idempotencyHmacKey() {
        return idempotencyHmacKey;
    }

    private static List<NumberedKey> parseFieldKeys(String configured) {
        if (configured == null || configured.isBlank()) {
            throw new KeyConfigurationException(CryptoProperties.FIELD_KEYS + " is not set; expected "
                    + "comma-separated id:base64 entries, the first one encrypts." + GENERATE_HINT);
        }
        List<NumberedKey> keys = new ArrayList<>();
        Set<Integer> ids = new HashSet<>();
        String[] entries = configured.split(",", -1);
        for (int position = 0; position < entries.length; position++) {
            NumberedKey key = parseEntry(entries[position].trim(), position + 1);
            if (!ids.add(key.id())) {
                throw new KeyConfigurationException(CryptoProperties.FIELD_KEYS + ": key id " + key.id()
                        + " is used more than once");
            }
            keys.add(key);
        }
        return keys;
    }

    private static NumberedKey parseEntry(String entry, int position) {
        String setting = CryptoProperties.FIELD_KEYS + " entry " + position;
        int separator = entry.indexOf(':');
        if (separator < 0 || !KEY_ID.matcher(entry.substring(0, separator)).matches()) {
            throw new KeyConfigurationException(setting + " is not id:base64 with a positive numeric id");
        }
        int id = Integer.parseInt(entry.substring(0, separator));
        return new NumberedKey(id, decodeKey(entry.substring(separator + 1), setting));
    }

    private static byte[] decodeKey(String encoded, String setting) {
        if (encoded == null || encoded.isBlank()) {
            throw new KeyConfigurationException(setting + " is not set." + GENERATE_HINT);
        }
        byte[] key;
        try {
            key = Base64.getDecoder().decode(encoded.trim());
        } catch (IllegalArgumentException notBase64) {
            throw new KeyConfigurationException(setting + " is not valid base64." + GENERATE_HINT, notBase64);
        }
        if (key.length != KEY_LENGTH_BYTES) {
            Arrays.fill(key, (byte) 0);
            throw new KeyConfigurationException(setting + " must be " + KEY_LENGTH_BYTES + " bytes (256 bits)."
                    + GENERATE_HINT);
        }
        return key;
    }

    /** A key shared between encryption and hashing would tie the two together; each key gets one purpose. */
    private static void requireSinglePurpose(byte[] hmacKey, List<NumberedKey> fieldKeys) {
        for (NumberedKey fieldKey : fieldKeys) {
            if (MessageDigest.isEqual(hmacKey, fieldKey.material())) {
                throw new KeyConfigurationException(CryptoProperties.IDEMPOTENCY_HMAC_KEY
                        + " must differ from every key of " + CryptoProperties.FIELD_KEYS);
            }
        }
    }

    private static KeysetHandle aesGcmKeyset(List<NumberedKey> keys) {
        try {
            AesGcmParameters parameters = AesGcmParameters.builder()
                    .setKeySizeBytes(KEY_LENGTH_BYTES)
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
                        .setKeyBytes(SecretBytes.copyFrom(key.material(), InsecureSecretKeyAccess.get()))
                        .setIdRequirement(key.id())
                        .build());
                keyset.addEntry(position == 0 ? entry.makePrimary() : entry);
            }
            return keyset.build();
        } catch (GeneralSecurityException failure) {
            throw new KeyConfigurationException("Cannot build the keyset of " + CryptoProperties.FIELD_KEYS, failure);
        }
    }

    private static KeysetHandle hmacKeyset(byte[] key) {
        try {
            HmacPrfKey hmacKey = HmacPrfKey.builder()
                    .setParameters(HmacPrfParameters.builder()
                            .setKeySizeBytes(KEY_LENGTH_BYTES)
                            .setHashType(HmacPrfParameters.HashType.SHA256)
                            .build())
                    .setKeyBytes(SecretBytes.copyFrom(key, InsecureSecretKeyAccess.get()))
                    .build();
            return KeysetHandle.newBuilder()
                    .addEntry(KeysetHandle.importKey(hmacKey).withFixedId(HMAC_KEY_ID).makePrimary())
                    .build();
        } catch (GeneralSecurityException failure) {
            throw new KeyConfigurationException("Cannot build the key of " + CryptoProperties.IDEMPOTENCY_HMAC_KEY,
                    failure);
        }
    }

    private record NumberedKey(int id, byte[] material) {
    }
}
