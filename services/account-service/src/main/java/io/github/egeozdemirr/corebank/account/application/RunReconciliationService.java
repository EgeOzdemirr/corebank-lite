package io.github.egeozdemirr.corebank.account.application;

import io.github.egeozdemirr.corebank.account.application.port.ReconciliationRunWriter;
import io.github.egeozdemirr.corebank.account.application.port.ReconciliationSnapshotReader;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationFindings;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRun;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunId;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The nightly balance check (ADR-0023): compares every customer account's stored balance with its ledger and adds up
 * the ledger per currency and per posting, then records the run with what it found. It never corrects anything:
 * corrections are new postings, decided by people (ADR-0002).
 */
@Service
public class RunReconciliationService {

    private final ReconciliationSnapshotReader snapshotReader;
    private final ReconciliationRunWriter runWriter;
    private final Clock clock;

    public RunReconciliationService(ReconciliationSnapshotReader snapshotReader, ReconciliationRunWriter runWriter,
                                    Clock clock) {
        this.snapshotReader = snapshotReader;
        this.runWriter = runWriter;
        this.clock = clock;
    }

    /**
     * One repeatable-read transaction: every check sees the same snapshot, so a posting committed in the middle of the
     * run cannot look like a difference between a balance and its ledger. The run's record is written in the same
     * transaction; it only inserts new rows, so it cannot conflict with the postings running beside it.
     */
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public ReconciliationRun reconcile() {
        Instant startedAt = clock.instant();
        ReconciliationFindings findings = snapshotReader.readFindings();
        ReconciliationRun run = new ReconciliationRun(ReconciliationRunId.newId(), startedAt, clock.instant(),
                SystemActor.RECONCILIATION.principal(), findings);
        runWriter.record(run);
        return run;
    }
}
