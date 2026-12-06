package io.github.egeozdemirr.corebank.transfer.infrastructure.crypto;

import java.io.Serial;

/** The configured keys are missing or malformed, so the service must not start. Never contains key material. */
public class KeyConfigurationException extends IllegalStateException {

    @Serial
    private static final long serialVersionUID = 1L;

    KeyConfigurationException(String message) {
        super(message);
    }

    KeyConfigurationException(String message, Throwable cause) {
        super(message, cause);
    }
}
