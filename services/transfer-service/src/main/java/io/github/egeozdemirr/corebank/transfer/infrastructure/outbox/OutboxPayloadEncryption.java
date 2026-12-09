package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox;

import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.outbox.OutboxPayloadCodec;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.ProtectedColumn;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Outbox messages carry names and IBANs, so they are stored only as ciphertext bound to their row (ADR-0014); the
 * relay decrypts them for Kafka, which carries them over TLS to its authorised users (ADR-0025).
 */
@Component
class OutboxPayloadEncryption implements OutboxPayloadCodec {

    private final FieldCipher cipher;

    OutboxPayloadEncryption(FieldCipher cipher) {
        this.cipher = cipher;
    }

    @Override
    public byte[] encode(String message, UUID eventId) {
        return cipher.encrypt(message, ProtectedColumn.OUTBOX_EVENT_PAYLOAD, eventId);
    }

    @Override
    public String decode(byte[] stored, UUID eventId) {
        return cipher.decrypt(stored, ProtectedColumn.OUTBOX_EVENT_PAYLOAD, eventId);
    }
}
