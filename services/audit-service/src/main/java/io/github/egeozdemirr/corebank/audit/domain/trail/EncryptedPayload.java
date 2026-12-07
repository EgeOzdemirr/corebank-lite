package io.github.egeozdemirr.corebank.audit.domain.trail;

import java.util.Arrays;
import java.util.Objects;

/**
 * The message encrypted for storage (format v2, ADR-0014). The chain hash covers these bytes, so the chain can be
 * verified without the key, and still after the key has been destroyed.
 */
public final class EncryptedPayload implements StoredPayload {

    private final byte[] ciphertext;

    public EncryptedPayload(byte[] ciphertext) {
        Objects.requireNonNull(ciphertext, "ciphertext");
        if (ciphertext.length == 0) {
            throw new IllegalArgumentException("A ciphertext is never empty");
        }
        this.ciphertext = ciphertext.clone();
    }

    public byte[] ciphertext() {
        return ciphertext.clone();
    }

    @Override
    public HashFormat hashFormat() {
        return HashFormat.V2;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof EncryptedPayload payload && Arrays.equals(ciphertext, payload.ciphertext);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(ciphertext);
    }

    @Override
    public String toString() {
        return "EncryptedPayload[" + ciphertext.length + " bytes]";
    }
}
