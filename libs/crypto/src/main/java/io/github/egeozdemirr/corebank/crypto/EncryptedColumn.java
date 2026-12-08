package io.github.egeozdemirr.corebank.crypto;

/**
 * A place where a service stores ciphertext: a table and column, or for a record outside the database a name of the
 * same form (ADR-0014). Each service lists its own in an enum. A ciphertext is bound to its column and row, so it
 * cannot be decrypted after being copied to another column or row.
 */
public interface EncryptedColumn {

    String table();

    String column();
}
