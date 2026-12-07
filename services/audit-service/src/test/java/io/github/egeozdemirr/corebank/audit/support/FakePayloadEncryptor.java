package io.github.egeozdemirr.corebank.audit.support;

import io.github.egeozdemirr.corebank.audit.application.port.PayloadEncryptor;
import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Stands in for the Tink cipher in application tests: the "ciphertext" is the event id and message with every byte
 * inverted, so it differs from the message, is bound to the event and can be read back by {@link #decrypt}.
 */
public final class FakePayloadEncryptor implements PayloadEncryptor {

    private static final String SEPARATOR = "\n";

    @Override
    public EncryptedPayload encrypt(UUID eventId, String payload) {
        return new EncryptedPayload(invert((eventId + SEPARATOR + payload).getBytes(StandardCharsets.UTF_8)));
    }

    /** The message, if {@code payload} was encrypted for {@code eventId}. */
    public static String decrypt(UUID eventId, EncryptedPayload payload) {
        String plaintext = new String(invert(payload.ciphertext()), StandardCharsets.UTF_8);
        String prefix = eventId + SEPARATOR;
        if (!plaintext.startsWith(prefix)) {
            throw new IllegalArgumentException("Encrypted for another event");
        }
        return plaintext.substring(prefix.length());
    }

    private static byte[] invert(byte[] bytes) {
        byte[] inverted = new byte[bytes.length];
        for (int index = 0; index < bytes.length; index++) {
            inverted[index] = (byte) ~bytes[index];
        }
        return inverted;
    }
}
