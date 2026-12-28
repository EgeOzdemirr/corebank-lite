package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import io.github.egeozdemirr.corebank.audit.application.port.PayloadKeys;
import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import io.github.egeozdemirr.corebank.audit.domain.trail.PlaintextPayload;
import io.github.egeozdemirr.corebank.audit.domain.trail.StoredPayload;
import io.github.egeozdemirr.corebank.crypto.EncryptionKeyIds;
import java.util.OptionalInt;
import org.springframework.stereotype.Component;

/** The ids of the service's payload keys, and the one a stored message names in its first bytes. */
@Component
public class KeysetPayloadKeys implements PayloadKeys {

    private final EncryptionKeyIds keyIds;

    public KeysetPayloadKeys(KeyMaterialSource keys) {
        this.keyIds = EncryptionKeyIds.of(keys.payloadEncryptionKeys());
    }

    @Override
    public boolean has(int keyId) {
        return keyIds.contains(keyId);
    }

    @Override
    public OptionalInt missingFor(StoredPayload payload) {
        return switch (payload) {
            case PlaintextPayload plaintext -> OptionalInt.empty();
            case EncryptedPayload encrypted -> missing(EncryptionKeyIds.neededBy(encrypted.ciphertext()));
        };
    }

    private OptionalInt missing(OptionalInt needed) {
        return needed.isPresent() && !has(needed.getAsInt()) ? needed : OptionalInt.empty();
    }
}
