package io.github.egeozdemirr.corebank.crypto;

import com.google.crypto.tink.KeysetHandle;
import java.nio.ByteBuffer;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Which keys a service has, and which one a stored ciphertext needs (ADR-0014). Every ciphertext of {@link FieldCipher}
 * starts with the id of its key in plaintext, so a value whose key is gone can be told from one that was changed.
 */
public final class EncryptionKeyIds {

    /** Tink's output prefix: this byte and the key's id, most significant byte first. */
    private static final byte VERSION = 1;
    private static final int PREFIX_BYTES = 1 + Integer.BYTES;

    private final Set<Integer> ids;

    private EncryptionKeyIds(Set<Integer> ids) {
        this.ids = ids;
    }

    public static EncryptionKeyIds of(KeysetHandle keys) {
        return new EncryptionKeyIds(IntStream.range(0, keys.size()).map(position -> keys.getAt(position).getId())
                .boxed().collect(Collectors.toUnmodifiableSet()));
    }

    public boolean contains(int keyId) {
        return ids.contains(keyId);
    }

    /** The id of the key that encrypted this value; empty if it does not look like a ciphertext. */
    public static OptionalInt neededBy(byte[] ciphertext) {
        return ciphertext.length > PREFIX_BYTES && ciphertext[0] == VERSION
                ? OptionalInt.of(ByteBuffer.wrap(ciphertext, 1, Integer.BYTES).getInt())
                : OptionalInt.empty();
    }

    /** What every ciphertext of this key starts with. */
    public static byte[] prefixOf(int keyId) {
        return ByteBuffer.allocate(PREFIX_BYTES).put(VERSION).putInt(keyId).array();
    }
}
