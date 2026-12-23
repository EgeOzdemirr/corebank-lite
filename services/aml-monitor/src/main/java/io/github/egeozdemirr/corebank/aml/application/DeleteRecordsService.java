package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.RecordDeletion;
import io.github.egeozdemirr.corebank.aml.domain.casework.RecordRetention;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Deletes the records of decided alerts once they have been kept long enough (K6, ADR-0034), each on record. */
@Service
public class DeleteRecordsService {

    private final DecidedRecords records;
    private final RecordDeletionEvents events;
    private final RecordRetention retention;
    private final Clock clock;

    public DeleteRecordsService(DecidedRecords records, RecordDeletionEvents events, RecordRetention retention,
                                Clock clock) {
        this.records = records;
        this.events = events;
        this.retention = retention;
        this.clock = clock;
    }

    /** @return how many cases were deleted */
    @Transactional
    public int deleteDueCases(int batchSize) {
        Instant now = clock.instant();
        return announced(records.deleteCases(retention.decidedBefore(now), now, batchSize));
    }

    /** @return how many dismissed alerts were deleted */
    @Transactional
    public int deleteDueDismissals(int batchSize) {
        Instant now = clock.instant();
        return announced(records.deleteDismissals(retention.decidedBefore(now), now, batchSize));
    }

    private int announced(List<RecordDeletion> deleted) {
        deleted.forEach(events::deleted);
        return deleted.size();
    }
}
