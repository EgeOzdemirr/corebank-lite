package io.github.egeozdemirr.corebank.audit.domain.trail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.audit.domain.trail.InvalidAuditEventException.Violation;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AuditTrailValuesTest {

    private static final Instant RECORDED_AT = Instant.parse("2026-12-04T10:00:00.000001Z");

    @Test
    void chainHash_acceptsOnlySixtyFourLowercaseHexDigits() {
        assertThat(ChainHash.GENESIS.hex()).hasSize(64).matches("0+");
        assertThatIllegalArgumentException().isThrownBy(() -> new ChainHash("ABC"));
        assertThatIllegalArgumentException().isThrownBy(() -> new ChainHash("A".repeat(64)));
        assertThatIllegalArgumentException().isThrownBy(() -> ChainHash.of(new byte[31]));
        assertThat(ChainHash.of(new byte[32])).isEqualTo(ChainHash.GENESIS);
        assertThat(ChainHash.GENESIS).hasToString(ChainHash.GENESIS.hex());
    }

    @Test
    void chainHead_startsAtZeroAndCannotGoNegative() {
        assertThat(ChainHead.GENESIS.sequenceNumber()).isZero();
        assertThat(ChainHead.GENESIS.nextSequenceNumber()).isEqualTo(1);
        assertThatIllegalArgumentException().isThrownBy(() -> new ChainHead(-1, ChainHash.GENESIS));
    }

    @Test
    void auditedEvent_refusesMissingFieldsAsInvalidEvents() {
        assertThatThrownBy(() -> new EventEnvelope(null, "TransferPosted", 1, "topic", Instant.EPOCH, "c", "a"))
                .isInstanceOfSatisfying(InvalidAuditEventException.class,
                        invalid -> assertThat(invalid.violation()).isEqualTo(Violation.MISSING_FIELD))
                .hasMessageContaining("eventId");
        assertThatThrownBy(() -> new EventEnvelope(UUID.randomUUID(), "T", 0, "topic", Instant.EPOCH, "c", "a"))
                .isInstanceOfSatisfying(InvalidAuditEventException.class,
                        invalid -> assertThat(invalid.violation()).isEqualTo(Violation.INVALID_FIELD));
        assertThatThrownBy(() -> new AuditedEvent(TestEvents.envelope(UUID.randomUUID()), null))
                .isInstanceOf(InvalidAuditEventException.class).hasMessageContaining("payload");
        assertThatThrownBy(() -> new AuditedEvent(null, "{}"))
                .isInstanceOf(InvalidAuditEventException.class).hasMessageContaining("envelope");
    }

    @Test
    void envelope_keepsMicrosecondsOnly() {
        EventEnvelope envelope = new EventEnvelope(UUID.randomUUID(), "T", 1, "topic",
                Instant.parse("2026-12-04T09:00:00.123456789Z"), "c", "a");

        assertThat(envelope.occurredAt()).isEqualTo(Instant.parse("2026-12-04T09:00:00.123456Z"));
    }

    /** Events, records and payloads end up in logs and assertion messages; the message never does. */
    @Test
    void textForms_neverShowTheMessage() {
        AuditedEvent event = TestEvents.event(UUID.randomUUID());

        assertThat(event.toString()).contains(event.envelope().eventId().toString())
                .doesNotContain(TestEvents.PERSONAL_DATA_MARKER);
        assertThat(new PlaintextPayload(event.payload()).toString()).doesNotContain(TestEvents.PERSONAL_DATA_MARKER);
        assertThat(new EncryptedPayload(new byte[] {1, 2, 3})).hasToString("EncryptedPayload[3 bytes]");
    }

    @Test
    void encryptedPayload_isAnImmutableNonEmptyValue() {
        byte[] bytes = {1, 2, 3};
        EncryptedPayload payload = new EncryptedPayload(bytes);
        bytes[0] = 9;
        payload.ciphertext()[1] = 9;

        assertThat(payload.ciphertext()).containsExactly(1, 2, 3);
        assertThat(payload).isEqualTo(new EncryptedPayload(new byte[] {1, 2, 3}))
                .hasSameHashCodeAs(new EncryptedPayload(new byte[] {1, 2, 3}))
                .isNotEqualTo(new EncryptedPayload(new byte[] {1, 2}));
        assertThatIllegalArgumentException().isThrownBy(() -> new EncryptedPayload(new byte[0]));
    }

    @Test
    void hashFormat_isReadFromItsTagOnly() {
        assertThat(HashFormat.fromTag("corebank-audit-chain/v1")).isEqualTo(HashFormat.V1);
        assertThat(HashFormat.fromTag("corebank-audit-chain/v2")).isEqualTo(HashFormat.V2);
        assertThat(new PlaintextPayload("{}").hashFormat()).isEqualTo(HashFormat.V1);
        assertThat(TestEvents.ciphertext("x").hashFormat()).isEqualTo(HashFormat.V2);
        assertThatIllegalArgumentException().isThrownBy(() -> HashFormat.fromTag("corebank-audit-chain/v3"));
    }

    @Test
    void append_linksTheRecordToTheHead() {
        AuditRecord first = append(ChainHead.GENESIS, RECORDED_AT);
        AuditRecord second = append(first.asHead(), RECORDED_AT);

        assertThat(first.sequenceNumber()).isEqualTo(1);
        assertThat(first.previousHash()).isEqualTo(ChainHash.GENESIS);
        assertThat(second.sequenceNumber()).isEqualTo(2);
        assertThat(second.previousHash()).isEqualTo(first.hash());
        assertThat(second.asHead()).isEqualTo(new ChainHead(2, second.hash()));
        assertThat(second.hashFormat()).isEqualTo(HashFormat.V2);
        assertThat(second.hashMatchesContent()).isTrue();
    }

    /** The stored copy of recordedAt has microseconds only; the hash must be computed over that copy. */
    @Test
    void append_hashesTheRecordedTimeAsItWillBeStored() {
        AuditRecord record = append(ChainHead.GENESIS, Instant.parse("2026-12-04T10:00:00.000001999Z"));

        AuditRecord stored = new AuditRecord(record.sequenceNumber(), record.envelope(), record.payload(),
                Instant.parse("2026-12-04T10:00:00.000001Z"), record.previousHash(), record.hash());

        assertThat(stored.hashMatchesContent()).isTrue();
    }

    @Test
    void record_detectsChangedContent() {
        AuditRecord record = append(ChainHead.GENESIS, RECORDED_AT);

        AuditRecord tampered = new AuditRecord(record.sequenceNumber(), record.envelope(),
                TestEvents.ciphertext("other"), record.recordedAt(), record.previousHash(), record.hash());

        assertThat(tampered.hashMatchesContent()).isFalse();
        assertThatIllegalArgumentException().isThrownBy(() -> new AuditRecord(0, record.envelope(),
                record.payload(), RECORDED_AT, ChainHash.GENESIS, ChainHash.GENESIS));
    }

    /** A v1 record keeps verifying under v1: its hash was computed over the plaintext message. */
    @Test
    void plaintextRecord_isVerifiedUnderItsOwnFormat() {
        EventEnvelope envelope = TestEvents.envelope(UUID.randomUUID());
        PlaintextPayload message = new PlaintextPayload("{\"note\":\"v1\"}");
        ChainHash hash = AuditRecordHasher.hash(1, envelope, message, RECORDED_AT, ChainHash.GENESIS);

        AuditRecord legacy = new AuditRecord(1, envelope, message, RECORDED_AT, ChainHash.GENESIS, hash);

        assertThat(legacy.hashFormat()).isEqualTo(HashFormat.V1);
        assertThat(legacy.hashMatchesContent()).isTrue();
    }

    private static AuditRecord append(ChainHead head, Instant recordedAt) {
        UUID eventId = UUID.randomUUID();
        return AuditRecord.append(head, TestEvents.envelope(eventId), TestEvents.ciphertext(eventId.toString()),
                recordedAt);
    }

    @Test
    void invalidEvent_keepsTheCauseTypeButNotItsMessage() {
        IllegalStateException parseError = new IllegalStateException(
                "Unexpected token '" + TestEvents.PERSONAL_DATA_MARKER + "'");

        InvalidAuditEventException invalid = new InvalidAuditEventException(Violation.MALFORMED_JSON, "message",
                parseError);

        assertThat(invalid).hasMessage("Event cannot be audited: MALFORMED_JSON (message)");
        assertThat(invalid.getCause()).hasMessageContaining(IllegalStateException.class.getName())
                .hasMessageNotContaining(TestEvents.PERSONAL_DATA_MARKER);
        assertThat(invalid.getCause().getStackTrace()).isEqualTo(parseError.getStackTrace());
    }
}
