package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.application.port.AuditChainHead;
import io.github.egeozdemirr.corebank.audit.application.port.DestroyedKeyMessages;
import io.github.egeozdemirr.corebank.audit.application.port.DestroyedKeys;
import io.github.egeozdemirr.corebank.audit.application.port.PayloadKeys;
import io.github.egeozdemirr.corebank.audit.domain.subject.KeyUsage;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Puts the destruction of a payload key on record (ADR-0014, ADR-0039). Destroying one erases every message it
 * encrypted. Without a record of it, nobody could tell that from a key that was lost.
 */
@Service
public class RecordDestroyedKeysService {

    public static final String EVENT_TYPE = "AuditPayloadKeyDestroyed";
    /**
     * With the key's id behind it, the record's correlation id. That field is not encrypted, and the chain's hash
     * covers it: the record still says which key it was once its own message has been erased as well.
     */
    public static final String CORRELATION_PREFIX = "payload-key:";
    static final String SYSTEM_ACTOR = "system:audit-payload-keys";
    private static final int SCHEMA_VERSION = 1;
    private static final Logger LOG = LoggerFactory.getLogger(RecordDestroyedKeysService.class);

    private final AuditChainHead chainHead;
    private final PayloadKeys payloadKeys;
    private final DestroyedKeys destroyedKeys;
    private final AuditChainRecorder chain;
    private final DestroyedKeyMessages messages;
    private final Clock clock;

    public RecordDestroyedKeysService(AuditChainHead chainHead, PayloadKeys payloadKeys, DestroyedKeys destroyedKeys,
                                      AuditChainRecorder chain, DestroyedKeyMessages messages, Clock clock) {
        this.chainHead = chainHead;
        this.payloadKeys = payloadKeys;
        this.destroyedKeys = destroyedKeys;
        this.chain = chain;
        this.messages = messages;
        this.clock = clock;
    }

    /**
     * Records those of the keys declared as destroyed that are not on record yet, each once.
     *
     * @throws IllegalStateException if the service still has one of them: what can be read was not destroyed
     */
    @Transactional
    public void record(Collection<Integer> declaredKeyIds) {
        declaredKeyIds.stream().filter(payloadKeys::has).findFirst().ifPresent(keyId -> {
            throw new IllegalStateException("Payload key " + keyId
                    + " is declared as destroyed, but the service still has it");
        });
        if (declaredKeyIds.isEmpty()) {
            return;
        }
        // Another instance that starts at the same time waits here and then finds the record.
        chainHead.lockForAppend();
        Collection<Integer> onRecord = destroyedKeys.recordedDestructions().keySet();
        declaredKeyIds.stream().distinct().filter(keyId -> !onRecord.contains(keyId)).forEach(this::append);
    }

    private void append(int keyId) {
        KeyUsage usage = destroyedKeys.usageOf(keyId);
        Instant now = clock.instant();
        EventEnvelope envelope = new EventEnvelope(UUID.randomUUID(), EVENT_TYPE, SCHEMA_VERSION,
                ReadAuditRecordsService.SOURCE, now, CORRELATION_PREFIX + keyId, SYSTEM_ACTOR);
        chain.append(new AuditedEvent(envelope, messages.messageOf(envelope, keyId, usage)));
        LOG.warn("Payload key {} is on record as destroyed; {} audit messages can no longer be read", keyId,
                usage.records());
    }
}
