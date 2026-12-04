package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.application.port.AuditChainHead;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailWriter;
import io.github.egeozdemirr.corebank.audit.application.port.ProcessedEvents;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHead;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Appends a delivered event to the audit chain exactly once (ADR-0010, ADR-0011).
 *
 * <p>One transaction marks the event as processed, locks the chain head, appends the record linked to the head and
 * moves the head. A redelivered event stops at the first step. If anything fails, nothing is kept and the consumer
 * retries the event; the offset is committed only after this transaction.
 */
@Service
public class RecordAuditEventService {

    private static final Logger LOG = LoggerFactory.getLogger(RecordAuditEventService.class);

    private final ProcessedEvents processedEvents;
    private final AuditChainHead chainHead;
    private final AuditTrailWriter trailWriter;
    private final Clock clock;

    public RecordAuditEventService(ProcessedEvents processedEvents, AuditChainHead chainHead,
                                   AuditTrailWriter trailWriter, Clock clock) {
        this.processedEvents = processedEvents;
        this.chainHead = chainHead;
        this.trailWriter = trailWriter;
        this.clock = clock;
    }

    @Transactional
    public RecordingOutcome record(AuditedEvent event) {
        if (!processedEvents.markProcessed(event.eventId(), clock.instant())) {
            LOG.info("Event already audited, delivery ignored: eventId={} topic={}", event.eventId(), event.topic());
            return RecordingOutcome.DUPLICATE;
        }
        ChainHead head = chainHead.lockForAppend();
        AuditRecord record = AuditRecord.append(head, event, clock.instant());
        trailWriter.append(record);
        chainHead.advanceTo(record.asHead());
        LOG.debug("Event audited: eventId={} sequenceNumber={}", event.eventId(), record.sequenceNumber());
        return RecordingOutcome.RECORDED;
    }
}
