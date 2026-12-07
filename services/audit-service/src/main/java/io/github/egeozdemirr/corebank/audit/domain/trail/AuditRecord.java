package io.github.egeozdemirr.corebank.audit.domain.trail;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * One link of the audit chain: an event's envelope, its stored message, its place in the chain and the hash that ties
 * it to the record before it. Records are only ever appended; the database refuses updates and deletes (ADR-0011).
 */
public record AuditRecord(long sequenceNumber, EventEnvelope envelope, StoredPayload payload, Instant recordedAt,
                          ChainHash previousHash, ChainHash hash) {

    public AuditRecord {
        Objects.requireNonNull(envelope, "envelope");
        Objects.requireNonNull(payload, "payload");
        Objects.requireNonNull(recordedAt, "recordedAt");
        Objects.requireNonNull(previousHash, "previousHash");
        Objects.requireNonNull(hash, "hash");
        if (sequenceNumber <= 0) {
            throw new IllegalArgumentException("Audit records are numbered from 1");
        }
    }

    /**
     * The record that follows {@code head}: next sequence number, linked to the head's hash. New records always hold
     * an encrypted message (ADR-0014); plaintext records exist only from before that.
     */
    public static AuditRecord append(ChainHead head, EventEnvelope envelope, EncryptedPayload payload,
                                     Instant recordedAt) {
        // Cut to the precision PostgreSQL stores, so the hash can be computed again from the stored record.
        Instant storedRecordedAt = recordedAt.truncatedTo(ChronoUnit.MICROS);
        long sequenceNumber = head.nextSequenceNumber();
        ChainHash hash = AuditRecordHasher.hash(sequenceNumber, envelope, payload, storedRecordedAt, head.hash());
        return new AuditRecord(sequenceNumber, envelope, payload, storedRecordedAt, head.hash(), hash);
    }

    public HashFormat hashFormat() {
        return payload.hashFormat();
    }

    /** Whether the stored hash still matches the stored content and previous hash, under the record's format. */
    public boolean hashMatchesContent() {
        return hash.equals(AuditRecordHasher.hash(sequenceNumber, envelope, payload, recordedAt, previousHash));
    }

    /** The chain head once this record is the last one. */
    public ChainHead asHead() {
        return new ChainHead(sequenceNumber, hash);
    }
}
