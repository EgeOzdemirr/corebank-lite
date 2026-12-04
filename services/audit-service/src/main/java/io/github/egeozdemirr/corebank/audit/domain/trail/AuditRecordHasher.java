package io.github.egeozdemirr.corebank.audit.domain.trail;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Computes the hash of an audit record (ADR-0011): SHA-256 over every stored field and the previous record's hash.
 *
 * <p>The input is canonical and unambiguous: a format tag first, then each field in a fixed order. Text is UTF-8,
 * prefixed with its length in bytes as a 4-byte big-endian integer, so no two different field lists can produce the
 * same bytes ("ab" + "c" differs from "a" + "bc"). Numbers are 8-byte big-endian integers; instants are microseconds
 * since the epoch. Changing anything here breaks every existing chain: a new format needs a new tag.
 */
public final class AuditRecordHasher {

    /** Identifies this input layout; part of every hash. */
    public static final String FORMAT = "corebank-audit-chain/v1";

    private static final String ALGORITHM = "SHA-256";

    private AuditRecordHasher() {
    }

    public static ChainHash hash(long sequenceNumber, AuditedEvent event, Instant recordedAt, ChainHash previousHash) {
        MessageDigest digest = newDigest();
        text(digest, FORMAT);
        number(digest, sequenceNumber);
        text(digest, event.eventId().toString());
        text(digest, event.eventType());
        number(digest, event.schemaVersion());
        text(digest, event.topic());
        instant(digest, event.occurredAt());
        text(digest, event.correlationId());
        text(digest, event.actorUserId());
        text(digest, event.payload());
        instant(digest, recordedAt);
        text(digest, previousHash.hex());
        return ChainHash.of(digest.digest());
    }

    private static void text(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }

    private static void number(MessageDigest digest, long value) {
        digest.update(ByteBuffer.allocate(Long.BYTES).putLong(value).array());
    }

    private static void instant(MessageDigest digest, Instant value) {
        number(digest, ChronoUnit.MICROS.between(Instant.EPOCH, value));
    }

    private static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance(ALGORITHM);
        } catch (NoSuchAlgorithmException exception) {
            // Every Java platform must provide SHA-256 (MessageDigest Javadoc); without it nothing can be audited.
            throw new IllegalStateException(ALGORITHM + " is not available", exception);
        }
    }
}
