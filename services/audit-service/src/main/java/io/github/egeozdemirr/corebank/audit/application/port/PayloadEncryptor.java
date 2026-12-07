package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import java.util.UUID;

/**
 * Encrypts an event's message before it is chained (ADR-0014). The ciphertext is bound to the event id, so it cannot
 * be read as the message of another record. Verification never needs this: the chain hash covers the ciphertext.
 */
public interface PayloadEncryptor {

    EncryptedPayload encrypt(UUID eventId, String payload);
}
