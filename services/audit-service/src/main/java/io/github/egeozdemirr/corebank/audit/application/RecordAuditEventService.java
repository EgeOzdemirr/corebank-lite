package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.application.port.AuditChainHead;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailWriter;
import io.github.egeozdemirr.corebank.audit.application.port.PayloadEncryptor;
import io.github.egeozdemirr.corebank.audit.application.port.ProcessedEvents;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHead;
import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Appends a delivered event to the audit chain exactly once (ADR-0010, ADR-0011).
 *
 * <p>One transaction marks the event as processed, encrypts its message (ADR-0014), locks the chain head, appends the
 * record linked to the head and moves the head. A redelivered event stops at the first step. The message is encrypted
 * before the head is locked, so appends of other events wait no longer than they must. If anything fails, nothing is
 * kept and the consumer retries the event; the offset is committed only after this transaction.
 */
@Service
public class RecordAuditEventService {

    private static final Logger LOG = LoggerFactory.getLogger(RecordAuditEventService.class);

    private final ProcessedEvents processedEvents;
    private final AuditChainHead chainHead;
    private final AuditTrailWriter trailWriter;
    private final PayloadEncryptor payloadEncryptor;
    private final Clock clock;

    public RecordAuditEventService(ProcessedEvents processedEvents, AuditChainHead chainHead,
                                   AuditTrailWriter trailWriter, PayloadEncryptor payloadEncryptor, Clock clock) {
        this.processedEvents = processedEvents;
        this.chainHead = chainHead;
        this.trailWriter = trailWriter;
        this.payloadEncryptor = payloadEncryptor;
        this.clock = clock;
    }

    @Transactional
    public RecordingOutcome record(AuditedEvent event) {
        EventEnvelope envelope = event.envelope();
        if (!processedEvents.markProcessed(envelope.eventId(), clock.instant())) {
            LOG.info("Event already audited, delivery ignored: eventId={} topic={}", envelope.eventId(),
                    envelope.topic());
            return RecordingOutcome.DUPLICATE;
        }
        EncryptedPayload payload = payloadEncryptor.encrypt(envelope.eventId(), event.payload());
        ChainHead head = chainHead.lockForAppend();
        AuditRecord record = AuditRecord.append(head, envelope, payload, clock.instant());
        trailWriter.append(record);
        chainHead.advanceTo(record.asHead());
        LOG.debug("Event audited: eventId={} sequenceNumber={}", envelope.eventId(), record.sequenceNumber());
        return RecordingOutcome.RECORDED;
    }
}
