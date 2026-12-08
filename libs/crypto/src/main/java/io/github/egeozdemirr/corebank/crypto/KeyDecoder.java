package io.github.egeozdemirr.corebank.crypto;

import java.util.Arrays;
import java.util.Base64;

/** Decodes one base64 key and checks that it is 256 bits; the message names the setting, never the key. */
final class KeyDecoder {

    /** AES-256 and HMAC-SHA256 keys. */
    static final int KEY_LENGTH_BYTES = 32;
    static final String GENERATE_HINT = " Generate a key with `openssl rand -base64 32`.";

    private KeyDecoder() {
    }

    static byte[] decode(String encoded, String setting) {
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
}
