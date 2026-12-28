package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.application.port.AuditRecordListing;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailReader;
import io.github.egeozdemirr.corebank.audit.application.port.IndexGenerations;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexRequirements;
import java.util.Optional;
import java.util.OptionalLong;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Finds a page of audit records: by their envelope, and by what they are about through the index (ADR-0039). */
@Component
public class ListAuditRecordsStep {

    private final AuditTrailReader trail;
    private final AuditRecordListing listing;
    private final IndexGenerations generations;
    private final IndexRequirements requirements;

    public ListAuditRecordsStep(AuditTrailReader trail, AuditRecordListing listing, IndexGenerations generations,
                                IndexRequirements requirements) {
        this.trail = trail;
        this.listing = listing;
        this.generations = generations;
        this.requirements = requirements;
    }

    /** @throws SubjectIndexNotBuiltException for a search by subject while there is no index that could answer it */
    @Transactional(propagation = Propagation.MANDATORY)
    public ListedAuditRecords list(AuditRecordQuery query) {
        Optional<IndexGeneration> index = query.filter().subjectIfRestricted().map(subject -> searchableIndex());
        long newest = trail.readHead().sequenceNumber();
        long upTo = Math.min(query.upTo().orElse(newest), newest);
        return new ListedAuditRecords(listing.listNewestFirst(query.filter(), query.page(), upTo), upTo,
                index.map(generation -> OptionalLong.of(generations.unindexedRecords(generation, upTo)))
                        .orElse(OptionalLong.empty()));
    }

    /** Held until the transaction ends, or a rebuild could take the index away between two queries of this list. */
    private IndexGeneration searchableIndex() {
        return generations.holdActive().filter(requirements::fits).orElseThrow(SubjectIndexNotBuiltException::new);
    }
}
