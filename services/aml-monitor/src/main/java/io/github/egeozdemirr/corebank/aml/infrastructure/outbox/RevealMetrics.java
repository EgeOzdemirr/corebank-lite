package io.github.egeozdemirr.corebank.aml.infrastructure.outbox;

import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * How often notes and parties are opened, by what was opened and why ({@code
 * aml_personal_data_revealed_total{data,reason}}); by whom only the audit trail says. Counted where every opening is
 * announced, and only once its transaction has committed: an opening that was undone showed nobody anything. Every
 * series is there at zero from the start (ADR-0018).
 */
@Component
class RevealMetrics {

    static final String REVEALED_METER = "aml.personal.data.revealed";
    static final String DATA_TAG = "data";
    static final String REASON_TAG = "reason";

    private final MeterRegistry meters;

    RevealMetrics(MeterRegistry meters) {
        this.meters = meters;
        for (RevealedData data : RevealedData.values()) {
            for (RevealReason reason : RevealReason.values()) {
                counter(data, reason);
            }
        }
    }

    /** Called inside the transaction that announces the opening. */
    void revealed(RevealedData data, RevealReason reason) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                counter(data, reason).increment();
            }
        });
    }

    /** The registry keeps one counter per pair. */
    private Counter counter(RevealedData data, RevealReason reason) {
        return Counter.builder(REVEALED_METER).description("Openings of notes and parties, or of the key to them")
                .tag(DATA_TAG, data.name())
                .tag(REASON_TAG, reason.name())
                .register(meters);
    }
}
