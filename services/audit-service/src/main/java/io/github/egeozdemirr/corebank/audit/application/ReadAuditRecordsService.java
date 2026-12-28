package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.application.port.AuditRecordListing;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailReadMessages;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailReader;
import io.github.egeozdemirr.corebank.audit.application.port.MaskedMessageReader;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lists audit records for a viewer with their messages masked (ADR-0021). Every read is itself a record of the chain:
 * who read, why, and which records, never what they said. The list and its record are one transaction, so a read that
 * cannot be recorded is not answered.
 */
@Service
public class ReadAuditRecordsService {

    static final String EVENT_TYPE = "AuditRecordsRead";
    /** In place of a topic: this service records its own event, which no topic carries. */
    public static final String SOURCE = "local:audit-service";
    private static final int SCHEMA_VERSION = 1;

    private final AuditTrailReader trail;
    private final AuditRecordListing listing;
    private final MaskedMessageReader messageReader;
    private final AuditTrailReadMessages readMessages;
    private final AuditChainRecorder chain;
    private final Clock clock;

    public ReadAuditRecordsService(AuditTrailReader trail, AuditRecordListing listing,
                                   MaskedMessageReader messageReader, AuditTrailReadMessages readMessages,
                                   AuditChainRecorder chain, Clock clock) {
        this.trail = trail;
        this.listing = listing;
        this.messageReader = messageReader;
        this.readMessages = readMessages;
        this.chain = chain;
        this.clock = clock;
    }

    @Transactional
    public AuditRecordList read(AuditRecordQuery query, AuditReader reader) {
        long newest = trail.readHead().sequenceNumber();
        long upTo = Math.min(query.upTo().orElse(newest), newest);
        PageResult<AuditRecordView> page = listing.listNewestFirst(query.filter(), query.page(), upTo)
                .map(record -> new AuditRecordView(record, messageReader.maskedMessageOf(record).orElse(null)));
        record(new AuditTrailRead(reader.reason(), query.filter(), query.page(), upTo, page.items().size(),
                page.totalItems()), reader);
        return new AuditRecordList(page, upTo);
    }

    private void record(AuditTrailRead read, AuditReader reader) {
        EventEnvelope envelope = new EventEnvelope(UUID.randomUUID(), EVENT_TYPE, SCHEMA_VERSION, SOURCE,
                clock.instant(), reader.correlationId(), reader.userId());
        chain.append(new AuditedEvent(envelope, readMessages.messageOf(envelope, read)));
    }
}
