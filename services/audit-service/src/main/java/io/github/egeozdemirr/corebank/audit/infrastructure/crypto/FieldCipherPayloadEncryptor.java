package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import io.github.egeozdemirr.corebank.audit.application.port.PayloadEncryptor;
import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Encrypts an audit record's message bound to its event id (ADR-0014). */
@Component
class FieldCipherPayloadEncryptor implements PayloadEncryptor {

    private final FieldCipher cipher;

    FieldCipherPayloadEncryptor(FieldCipher cipher) {
        this.cipher = cipher;
    }

    @Override
    public EncryptedPayload encrypt(UUID eventId, String payload) {
        return new EncryptedPayload(cipher.encrypt(payload, ProtectedColumn.AUDIT_RECORD_PAYLOAD, eventId));
    }
}
