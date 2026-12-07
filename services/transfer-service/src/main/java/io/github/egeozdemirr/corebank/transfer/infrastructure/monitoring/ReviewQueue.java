package io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring;

/** The two review queues of transfer-service (ADR-0005, ADR-0016), as named in the {@code queue} label. */
enum ReviewQueue {
    TRANSFER("transfer"),
    REVERSAL("reversal");

    private final String label;

    ReviewQueue(String label) {
        this.label = label;
    }

    String label() {
        return label;
    }
}
