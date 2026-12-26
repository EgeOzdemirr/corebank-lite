package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.application.port.ProcessedEvents;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Appends a delivered event to the audit chain exactly once (ADR-0010, ADR-0011).
 *
 * <p>One transaction marks the event as processed and appends it. A redelivered event stops at the first step. If
 * anything fails, nothing is kept and the consumer retries the event; the offset is committed only after this
 * transaction.
 */
@Service
public class RecordAuditEventService {

    private static final Logger LOG = LoggerFactory.getLogger(RecordAuditEventService.class);

    private final ProcessedEvents processedEvents;
    private final AuditChainRecorder chain;
    private final Clock clock;

    public RecordAuditEventService(ProcessedEvents processedEvents, AuditChainRecorder chain, Clock clock) {
        this.processedEvents = processedEvents;
        this.chain = chain;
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
        AuditRecord record = chain.append(event);
        LOG.debug("Event audited: eventId={} sequenceNumber={}", envelope.eventId(), record.sequenceNumber());
        return RecordingOutcome.RECORDED;
    }
}
