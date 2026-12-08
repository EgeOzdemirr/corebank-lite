package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.application.port.AuditRecordListing;
import io.github.egeozdemirr.corebank.audit.application.port.MaskedMessageReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lists audit records for a viewer with their messages masked (ADR-0021). Every read leaves one access log line: who
 * read, which page and filter, and how many records were returned; never a record's content.
 */
@Service
public class ReadAuditRecordsService {

    private static final Logger LOG = LoggerFactory.getLogger(ReadAuditRecordsService.class);

    private final AuditRecordListing listing;
    private final MaskedMessageReader messageReader;

    public ReadAuditRecordsService(AuditRecordListing listing, MaskedMessageReader messageReader) {
        this.listing = listing;
        this.messageReader = messageReader;
    }

    /** {@code readerUserId} is the token's subject, recorded in the access log line. */
    @Transactional(readOnly = true)
    public PageResult<AuditRecordView> read(AuditRecordFilter filter, PageQuery pageQuery, String readerUserId) {
        PageResult<AuditRecordView> page = listing.listNewestFirst(filter, pageQuery)
                .map(record -> new AuditRecordView(record, messageReader.maskedMessageOf(record).orElse(null)));
        LOG.info("Audit records read: reader={}, page={}, size={}, correlationId={}, eventType={}, returned={}",
                readerUserId, pageQuery.page(), pageQuery.size(), filter.correlationIdIfRestricted().orElse("any"),
                filter.eventTypeIfRestricted().orElse("any"), page.items().size());
        return page;
    }
}
