package io.github.egeozdemirr.corebank.audit.support;

import io.github.egeozdemirr.corebank.audit.application.AuditRecordFilter;
import io.github.egeozdemirr.corebank.audit.application.PageQuery;
import io.github.egeozdemirr.corebank.audit.application.PageResult;
import io.github.egeozdemirr.corebank.audit.application.port.AuditChainHead;
import io.github.egeozdemirr.corebank.audit.application.port.AuditRecordListing;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailReader;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailWriter;
import io.github.egeozdemirr.corebank.audit.application.port.ProcessedEvents;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHead;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.UnaryOperator;

/** In-memory fake of every audit port, with ways to tamper with the stored chain the way an intruder would. */
public final class InMemoryAuditTrail implements ProcessedEvents, AuditChainHead, AuditTrailWriter, AuditTrailReader,
        AuditRecordListing {

    private final Set<UUID> processed = new HashSet<>();
    private final TreeMap<Long, AuditRecord> records = new TreeMap<>();
    private final List<Integer> pageReads = new ArrayList<>();
    private ChainHead head = ChainHead.GENESIS;
    private boolean headLocked;
    private InMemorySubjectIndex index = new InMemorySubjectIndex();

    /** Where a search by subject looks. */
    public void searchThrough(InMemorySubjectIndex subjectIndex) {
        index = subjectIndex;
    }

    @Override
    public boolean markProcessed(UUID eventId, Instant processedAt) {
        return processed.add(eventId);
    }

    @Override
    public ChainHead lockForAppend() {
        headLocked = true;
        return head;
    }

    @Override
    public void advanceTo(ChainHead newHead) {
        if (!headLocked || newHead.sequenceNumber() != head.nextSequenceNumber()) {
            throw new IllegalStateException("The head moves forward one locked step at a time");
        }
        head = newHead;
        headLocked = false;
    }

    @Override
    public void append(AuditRecord record) {
        if (records.putIfAbsent(record.sequenceNumber(), record) != null) {
            throw new IllegalStateException("Sequence number taken: " + record.sequenceNumber());
        }
    }

    @Override
    public ChainHead readHead() {
        return head;
    }

    @Override
    public List<AuditRecord> readAfter(long sequenceNumber, int limit) {
        List<AuditRecord> page = records.tailMap(sequenceNumber, false).values().stream().limit(limit).toList();
        pageReads.add(page.size());
        return page;
    }

    @Override
    public PageResult<AuditRecord> listNewestFirst(AuditRecordFilter filter, PageQuery pageQuery, long upTo) {
        List<AuditRecord> matching = records.headMap(upTo, true).descendingMap().values().stream()
                .filter(record -> filter.correlationIdIfRestricted()
                        .map(record.envelope().correlationId()::equals).orElse(true))
                .filter(record -> filter.eventTypeIfRestricted()
                        .map(record.envelope().eventType()::equals).orElse(true))
                .filter(record -> filter.subjectIfRestricted()
                        .map(subject -> index.recordsAbout(subject).contains(record.sequenceNumber())).orElse(true))
                .toList();
        List<AuditRecord> onPage = matching.stream().skip(pageQuery.offset()).limit(pageQuery.size()).toList();
        return new PageResult<>(onPage, pageQuery.page(), pageQuery.size(), matching.size());
    }

    public List<AuditRecord> records() {
        return List.copyOf(records.values());
    }

    /** Sizes of the pages handed out, in order. */
    public List<Integer> pageReads() {
        return List.copyOf(pageReads);
    }

    public void replace(long sequenceNumber, UnaryOperator<AuditRecord> change) {
        records.computeIfPresent(sequenceNumber, (number, record) -> change.apply(record));
    }

    public void remove(long sequenceNumber) {
        records.remove(sequenceNumber);
    }

    public void forceHead(ChainHead forced) {
        head = forced;
    }
}
