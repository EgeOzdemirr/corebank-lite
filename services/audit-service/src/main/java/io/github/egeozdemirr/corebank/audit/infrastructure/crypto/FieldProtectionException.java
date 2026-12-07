package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import java.io.Serial;

/**
 * A protected value could not be encrypted or decrypted: the key is missing or wrong, or the ciphertext was changed
 * or moved to another row. The message names the column and row, never the value.
 */
public class FieldProtectionException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    FieldProtectionException(String message, Throwable cause) {
        super(message, cause);
    }
}
