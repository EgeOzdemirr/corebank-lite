package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import io.github.egeozdemirr.corebank.audit.domain.trail.PlaintextPayload;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import org.springframework.stereotype.Component;

/**
 * An audit record's message in plaintext: decrypted, bound to its event id, or as stored for a record from before
 * ADR-0014. For adapters that mask it (ADR-0021) or read what it is about (ADR-0039); it goes no further than them.
 */
@Component
public class StoredMessages {

    private final FieldCipher cipher;

    public StoredMessages(FieldCipher cipher) {
        this.cipher = cipher;
    }

    /** Fails with a FieldProtectionException if the message cannot be decrypted. */
    public String plaintextOf(AuditRecord record) {
        return switch (record.payload()) {
            case PlaintextPayload plaintext -> plaintext.text();
            case EncryptedPayload encrypted -> cipher.decrypt(encrypted.ciphertext(),
                    ProtectedColumn.AUDIT_RECORD_PAYLOAD, record.envelope().eventId());
        };
    }
}
