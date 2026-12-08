package io.github.egeozdemirr.corebank.crypto;

import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.util.SecretBytes;
import java.security.MessageDigest;
import java.util.Arrays;

/**
 * A key id and its secret material. A class rather than a record: the material is decoded here and wiped once the
 * keyset is built, so it never leaves and only the operations the keysets need are offered; a record would also hand
 * out the array and compare and print it by reference.
 */
final class NumberedKey {

    private final int id;
    private final byte[] material;

    NumberedKey(int id, String encodedMaterial, String setting) {
        this.id = id;
        this.material = KeyDecoder.decode(encodedMaterial, setting);
    }

    int id() {
        return id;
    }

    boolean hasMaterial(byte[] other) {
        return MessageDigest.isEqual(material, other);
    }

    SecretBytes secretBytes() {
        return SecretBytes.copyFrom(material, InsecureSecretKeyAccess.get());
    }

    void wipe() {
        Arrays.fill(material, (byte) 0);
    }
}
