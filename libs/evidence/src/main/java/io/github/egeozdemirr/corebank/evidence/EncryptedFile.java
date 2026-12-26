package io.github.egeozdemirr.corebank.evidence;

/**
 * A file of a pack that only its own key opens. The manifest names its part, so that its reader knows which key to ask
 * for, and has the digest of the encrypted bytes only: one of the text would let anybody test a guess of it for ever.
 */
public final class EncryptedFile {

    private final String part;
    private final PackFile file;

    private EncryptedFile(String part, PackFile file) {
        this.part = part;
        this.file = file;
    }

    /** @param key made for this file and used for no other */
    public static EncryptedFile of(String part, String path, byte[] plaintext, PackKey key) {
        return new EncryptedFile(part, new PackFile(path, OpenSslEncryption.encrypt(plaintext, key)));
    }

    String part() {
        return part;
    }

    PackFile file() {
        return file;
    }
}
