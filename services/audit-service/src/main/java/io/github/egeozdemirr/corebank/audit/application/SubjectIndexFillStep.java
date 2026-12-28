package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailReader;
import io.github.egeozdemirr.corebank.audit.application.port.IndexGenerations;
import io.github.egeozdemirr.corebank.audit.application.port.SubjectIndex;
import io.github.egeozdemirr.corebank.audit.application.port.SubjectReader;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import java.util.List;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fills a generation of the subject index with the records the chain already had (ADR-0039), a page at a time. The rows
 * and how far they reach are one transaction, so a build that stops goes on where it was.
 */
public class SubjectIndexFillStep {

    private final AuditTrailReader trail;
    private final SubjectReader subjectReader;
    private final SubjectIndex index;
    private final IndexGenerations generations;
    private final int pageSize;

    /** {@code pageSize} is positive; the configuration checks it at startup. */
    public SubjectIndexFillStep(AuditTrailReader trail, SubjectReader subjectReader, SubjectIndex index,
                              IndexGenerations generations, int pageSize) {
        this.trail = trail;
        this.subjectReader = subjectReader;
        this.index = index;
        this.generations = generations;
        this.pageSize = pageSize;
    }

    /** The generation as it is after the next page. A record missing from the chain is not this step's to report. */
    @Transactional
    public IndexGeneration fillNextPage(IndexGeneration generation) {
        List<AuditRecord> page = trail.readAfter(generation.filledUpTo(), pageSize).stream()
                .filter(record -> record.sequenceNumber() <= generation.backfillUpTo())
                .toList();
        page.forEach(record -> index.fill(generation, record.sequenceNumber(), subjectReader.subjectsOf(record)));
        long filledUpTo = page.size() < pageSize ? generation.backfillUpTo() : page.getLast().sequenceNumber();
        return generations.filledUpTo(generation, filledUpTo);
    }
}
