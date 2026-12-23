package io.github.egeozdemirr.corebank.aml.infrastructure.evidence;

import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encrypts as {@code openssl enc -aes-256-ctr -pbkdf2 -md sha256 -iter 600000 -pass} does, so that whoever holds the
 * key can open the file for as long as there is an OpenSSL, without this service (ADR-0034). The mode does not
 * authenticate: that the file is the one written here is what the manifest's digest proves, before anyone decrypts it.
 */
final class OpenSslEncryption {

    static final String CIPHER = "aes-256-ctr";
    /** The key is random already; the count is OWASP's, so that nobody has to ask whether a smaller one would do. */
    static final int ITERATIONS = 600_000;

    private static final byte[] MAGIC = "Salted__".getBytes(StandardCharsets.US_ASCII);
    private static final int SALT_BYTES = 8;
    private static final int KEY_BYTES = 32;
    private static final int IV_BYTES = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    private OpenSslEncryption() {
    }

    /**
     * S3329 asks for an initialisation vector straight from a random generator. OpenSSL's password format has no place
     * for one: it derives the vector, with the AES key, from the pass phrase and the salt in the file's header. What
     * the rule protects holds here: the salt is random for every file and the key is made for one file, so no pair of
     * AES key and vector is used twice. Passing a random vector would mean {@code openssl -K}, which shows the key in
     * the process list of whoever opens the file (ADR-0034, the owner's decision of 2026-12-23).
     */
    @SuppressWarnings("java:S3329")
    static byte[] encrypt(byte[] plaintext, EvidenceKey key) {
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        try {
            byte[] derived = derive(key, salt);
            Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(derived, 0, KEY_BYTES, "AES"),
                    new IvParameterSpec(derived, KEY_BYTES, IV_BYTES));
            byte[] ciphertext = cipher.doFinal(plaintext);
            return ByteBuffer.allocate(MAGIC.length + SALT_BYTES + ciphertext.length)
                    .put(MAGIC).put(salt).put(ciphertext).array();
        } catch (GeneralSecurityException unavailable) {
            throw new IllegalStateException("the evidence was not encrypted", unavailable);
        }
    }

    private static byte[] derive(EvidenceKey key, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec specification = new PBEKeySpec(key.hex().toCharArray(), salt, ITERATIONS,
                (KEY_BYTES + IV_BYTES) * Byte.SIZE);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(specification).getEncoded();
        } finally {
            specification.clearPassword();
        }
    }
}
