package io.github.egeozdemirr.corebank.aml.infrastructure.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePart;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

class RevealMetricsTest {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final RevealMetrics metrics = new RevealMetrics(meters);

    @BeforeEach
    void beginTransaction() {
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void endTransaction() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void everyKindAndReasonIsThereAtZeroFromTheStart() {
        assertThat(meters.find(RevealMetrics.REVEALED_METER).counters())
                .hasSize(RevealedData.values().length * RevealReason.values().length)
                .allSatisfy(counter -> assertThat(Math.round(counter.count())).isZero());
    }

    @Test
    void anOpeningCounts_onceItsTransactionHasCommitted() {
        metrics.revealed(RevealedData.CASE_NOTES, RevealReason.AUDIT_SAMPLING);
        assertThat(revealed(RevealedData.CASE_NOTES, RevealReason.AUDIT_SAMPLING)).isZero();

        TransactionSynchronizationUtils.triggerAfterCommit();

        assertThat(revealed(RevealedData.CASE_NOTES, RevealReason.AUDIT_SAMPLING)).isOne();
        assertThat(revealed(RevealedData.CASE_NOTES, RevealReason.INVESTIGATION)).isZero();
        assertThat(revealed(RevealedData.TRANSFER_PARTIES, RevealReason.AUDIT_SAMPLING)).isZero();
    }

    @Test
    void theKeysOfTheTwoPartsOfAPack_countApart() {
        assertThat(RevealedData.keyOf(EvidencePart.NOTES)).isEqualTo(RevealedData.EVIDENCE_NOTES_KEY);
        assertThat(RevealedData.keyOf(EvidencePart.PARTIES)).isEqualTo(RevealedData.EVIDENCE_PARTIES_KEY);
    }

    private long revealed(RevealedData data, RevealReason reason) {
        return Math.round(meters.get(RevealMetrics.REVEALED_METER).tags(RevealMetrics.DATA_TAG, data.name(),
                RevealMetrics.REASON_TAG, reason.name()).counter().count());
    }
}
