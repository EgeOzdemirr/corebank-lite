package io.github.egeozdemirr.corebank.audit.domain.trail;

import java.util.Objects;

/**
 * The last record of the chain: its sequence number and hash. It is stored apart from the records, so deleting
 * records at the end of the chain is detected too (ADR-0011).
 */
public record ChainHead(long sequenceNumber, ChainHash hash) {

    /** The head of an empty chain. */
    public static final ChainHead GENESIS = new ChainHead(0, ChainHash.GENESIS);

    public ChainHead {
        Objects.requireNonNull(hash, "hash");
        if (sequenceNumber < 0) {
            throw new IllegalArgumentException("A chain head's sequence number cannot be negative");
        }
    }

    public long nextSequenceNumber() {
        return sequenceNumber + 1;
    }
}
