package io.github.egeozdemirr.corebank.audit.support;

import io.github.egeozdemirr.corebank.audit.application.port.DestroyedKeys;
import io.github.egeozdemirr.corebank.audit.application.port.PayloadKeys;
import io.github.egeozdemirr.corebank.audit.domain.subject.KeyUsage;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.StoredPayload;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/** The keys of a service, and which record needs which: because the test said so. */
public final class FakePayloadKeys implements PayloadKeys, DestroyedKeys {

    private final Set<Integer> present = new HashSet<>(Set.of(1));
    private final Map<StoredPayload, Integer> keyOfMessage = new HashMap<>();
    private final Map<Integer, Long> destructions = new HashMap<>();

    /** The message of this record needs a key the service has not got. */
    public void loseKeyOf(AuditRecord record, int keyId) {
        present.remove(keyId);
        keyOfMessage.put(record.payload(), keyId);
    }

    public void recordDestruction(int keyId, long sequenceNumber) {
        destructions.put(keyId, sequenceNumber);
    }

    @Override
    public boolean has(int keyId) {
        return present.contains(keyId);
    }

    @Override
    public OptionalInt missingFor(StoredPayload payload) {
        Integer keyId = keyOfMessage.get(payload);
        return keyId == null || has(keyId) ? OptionalInt.empty() : OptionalInt.of(keyId);
    }

    @Override
    public Map<Integer, Long> recordedDestructions() {
        return Map.copyOf(destructions);
    }

    @Override
    public KeyUsage usageOf(int keyId) {
        return new KeyUsage(keyOfMessage.values().stream().filter(used -> used == keyId).count(), Optional.empty());
    }
}
