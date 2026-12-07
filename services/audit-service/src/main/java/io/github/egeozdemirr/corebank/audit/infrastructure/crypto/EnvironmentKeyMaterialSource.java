package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.aead.AesGcmKey;
import com.google.crypto.tink.aead.AesGcmParameters;
import com.google.crypto.tink.util.SecretBytes;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Keys from the environment, for local runs and tests (ADR-0014). Every problem stops the service at startup with a
 * message that names the setting and never the key: an empty or malformed list, a duplicate id, and a key that is
 * not 256 bits.
 */
public final class EnvironmentKeyMaterialSource implements KeyMaterialSource {

    /** AES-256 keys. */
    static final int KEY_LENGTH_BYTES = 32;
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BYTES = 16;
    /** Tink key ids are positive 32-bit integers; nine digits keep every accepted id in range. */
    private static final Pattern KEY_ID = Pattern.compile("[1-9]\\d{0,8}");
    private static final String GENERATE_HINT = " Generate a key with `openssl rand -base64 32`.";

    private final KeysetHandle payloadEncryptionKeys;

    public EnvironmentKeyMaterialSource(CryptoProperties properties) {
        List<NumberedKey> payloadKeys = parsePayloadKeys(properties.payloadKeys());
        try {
            this.payloadEncryptionKeys = aesGcmKeyset(payloadKeys);
        } finally {
            payloadKeys.forEach(key -> Arrays.fill(key.material(), (byte) 0));
        }
    }

    @Override
    public KeysetHandle payloadEncryptionKeys() {
        return payloadEncryptionKeys;
    }

    private static List<NumberedKey> parsePayloadKeys(String configured) {
        if (configured == null || configured.isBlank()) {
            throw new KeyConfigurationException(CryptoProperties.PAYLOAD_KEYS + " is not set; expected "
                    + "comma-separated id:base64 entries, the first one encrypts." + GENERATE_HINT);
        }
        List<NumberedKey> keys = new ArrayList<>();
        Set<Integer> ids = new HashSet<>();
        String[] entries = configured.split(",", -1);
        for (int position = 0; position < entries.length; position++) {
            NumberedKey key = parseEntry(entries[position].trim(), position + 1);
            if (!ids.add(key.id())) {
                throw new KeyConfigurationException(CryptoProperties.PAYLOAD_KEYS + ": key id " + key.id()
                        + " is used more than once");
            }
            keys.add(key);
        }
        return keys;
    }

    private static NumberedKey parseEntry(String entry, int position) {
        String setting = CryptoProperties.PAYLOAD_KEYS + " entry " + position;
        int separator = entry.indexOf(':');
        if (separator < 0 || !KEY_ID.matcher(entry.substring(0, separator)).matches()) {
            throw new KeyConfigurationException(setting + " is not id:base64 with a positive numeric id");
        }
        int id = Integer.parseInt(entry.substring(0, separator));
        return new NumberedKey(id, decodeKey(entry.substring(separator + 1), setting));
    }

    private static byte[] decodeKey(String encoded, String setting) {
        if (encoded.isBlank()) {
            throw new KeyConfigurationException(setting + " has no key." + GENERATE_HINT);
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
            throw new KeyConfigurationException("Cannot build the keyset of " + CryptoProperties.PAYLOAD_KEYS,
                    failure);
        }
    }

    private record NumberedKey(int id, byte[] material) {
    }
}
