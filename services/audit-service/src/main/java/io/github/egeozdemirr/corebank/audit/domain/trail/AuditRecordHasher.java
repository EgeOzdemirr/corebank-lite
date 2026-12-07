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
 * <p>The input is canonical and unambiguous: the format tag first, then each field in a fixed order. Text is UTF-8,
 * prefixed with its length in bytes as a 4-byte big-endian integer, so no two different field lists can produce the
 * same bytes ("ab" + "c" differs from "a" + "bc"); bytes get the same prefix. Numbers are 8-byte big-endian integers;
 * instants are microseconds since the epoch.
 *
 * <p>The two formats differ only in their tag and in the message field: {@link HashFormat#V1} hashes the message
 * text, {@link HashFormat#V2} the ciphertext bytes as stored (ADR-0014). Changing anything here breaks every existing
 * chain: a new layout needs a new tag.
 */
public final class AuditRecordHasher {

    private static final String ALGORITHM = "SHA-256";

    private AuditRecordHasher() {
    }

    public static ChainHash hash(long sequenceNumber, EventEnvelope envelope, StoredPayload payload,
                                 Instant recordedAt, ChainHash previousHash) {
        MessageDigest digest = newDigest();
        text(digest, payload.hashFormat().tag());
        number(digest, sequenceNumber);
        text(digest, envelope.eventId().toString());
        text(digest, envelope.eventType());
        number(digest, envelope.schemaVersion());
        text(digest, envelope.topic());
        instant(digest, envelope.occurredAt());
        text(digest, envelope.correlationId());
        text(digest, envelope.actorUserId());
        switch (payload) {
            case PlaintextPayload plaintext -> text(digest, plaintext.text());
            case EncryptedPayload encrypted -> bytes(digest, encrypted.ciphertext());
        }
        instant(digest, recordedAt);
        text(digest, previousHash.hex());
        return ChainHash.of(digest.digest());
    }

    private static void text(MessageDigest digest, String value) {
        bytes(digest, value.getBytes(StandardCharsets.UTF_8));
    }

    private static void bytes(MessageDigest digest, byte[] value) {
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(value.length).array());
        digest.update(value);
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
