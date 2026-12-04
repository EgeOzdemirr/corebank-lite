package io.github.egeozdemirr.corebank.audit.domain.trail;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * One link of the audit chain: an event, its place in the chain and the hash that ties it to the record before it.
 * Records are only ever appended; the database refuses updates and deletes (ADR-0011).
 */
public record AuditRecord(long sequenceNumber, AuditedEvent event, Instant recordedAt, ChainHash previousHash,
                          ChainHash hash) {

    public AuditRecord {
        Objects.requireNonNull(event, "event");
        Objects.requireNonNull(recordedAt, "recordedAt");
        Objects.requireNonNull(previousHash, "previousHash");
        Objects.requireNonNull(hash, "hash");
        if (sequenceNumber <= 0) {
            throw new IllegalArgumentException("Audit records are numbered from 1");
        }
    }

    /** The record that follows {@code head}: next sequence number, linked to the head's hash. */
    public static AuditRecord append(ChainHead head, AuditedEvent event, Instant recordedAt) {
        // Cut to the precision PostgreSQL stores, so the hash can be computed again from the stored record.
        Instant storedRecordedAt = recordedAt.truncatedTo(ChronoUnit.MICROS);
        long sequenceNumber = head.nextSequenceNumber();
        ChainHash hash = AuditRecordHasher.hash(sequenceNumber, event, storedRecordedAt, head.hash());
        return new AuditRecord(sequenceNumber, event, storedRecordedAt, head.hash(), hash);
    }

    /** Whether the stored hash still matches the stored content and previous hash. */
    public boolean hashMatchesContent() {
        return hash.equals(AuditRecordHasher.hash(sequenceNumber, event, recordedAt, previousHash));
    }

    /** The chain head once this record is the last one. */
    public ChainHead asHead() {
        return new ChainHead(sequenceNumber, hash);
    }
}
