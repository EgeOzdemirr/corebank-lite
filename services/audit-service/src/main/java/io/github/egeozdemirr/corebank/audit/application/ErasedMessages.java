package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.application.port.DestroyedKeys;
import io.github.egeozdemirr.corebank.audit.application.port.PayloadKeys;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import java.util.Map;
import java.util.OptionalInt;
import org.springframework.stereotype.Component;

/**
 * Tells a message that was erased from one that cannot be read for no known reason (ADR-0039). Erased is only what a
 * record of the chain explains: the service has not got the key that encrypted the message, and that key was destroyed
 * on record after the message was written.
 */
@Component
public class ErasedMessages {

    private final PayloadKeys payloadKeys;
    private final DestroyedKeys destroyedKeys;

    public ErasedMessages(PayloadKeys payloadKeys, DestroyedKeys destroyedKeys) {
        this.payloadKeys = payloadKeys;
        this.destroyedKeys = destroyedKeys;
    }

    /** What the chain says now; read once for a whole walk. */
    Explanations onRecord() {
        return new Explanations(payloadKeys, destroyedKeys.recordedDestructions());
    }

    /** @param destructions the sequence number of the record of each key's destruction, by the key's id */
    record Explanations(PayloadKeys payloadKeys, Map<Integer, Long> destructions) {

        Explanations {
            destructions = Map.copyOf(destructions);
        }

        /** The destroyed key that explains why this record cannot be read; empty if nothing does. */
        OptionalInt destroyedKeyOf(AuditRecord record) {
            OptionalInt missing = payloadKeys.missingFor(record.payload());
            return missing.isPresent() && isDestroyedAfter(record, missing.getAsInt()) ? missing : OptionalInt.empty();
        }

        private boolean isDestroyedAfter(AuditRecord record, int keyId) {
            return destructions.getOrDefault(keyId, 0L) > record.sequenceNumber();
        }
    }
}
