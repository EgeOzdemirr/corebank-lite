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
        assertThatThrownBy(() -> new AuditedEvent(null, "TransferPosted", 1, "topic", Instant.EPOCH, "c", "a", "{}"))
                .isInstanceOfSatisfying(InvalidAuditEventException.class,
                        invalid -> assertThat(invalid.violation()).isEqualTo(Violation.MISSING_FIELD))
                .hasMessageContaining("eventId");
        assertThatThrownBy(() -> new AuditedEvent(UUID.randomUUID(), "T", 1, "topic", Instant.EPOCH, "c", "a", null))
                .isInstanceOf(InvalidAuditEventException.class).hasMessageContaining("payload");
        assertThatThrownBy(() -> new AuditedEvent(UUID.randomUUID(), "T", 0, "topic", Instant.EPOCH, "c", "a", "{}"))
                .isInstanceOfSatisfying(InvalidAuditEventException.class,
                        invalid -> assertThat(invalid.violation()).isEqualTo(Violation.INVALID_FIELD));
    }

    @Test
    void auditedEvent_keepsMicrosecondsOnly() {
        AuditedEvent event = new AuditedEvent(UUID.randomUUID(), "T", 1, "topic",
                Instant.parse("2026-12-04T09:00:00.123456789Z"), "c", "a", "{}");

        assertThat(event.occurredAt()).isEqualTo(Instant.parse("2026-12-04T09:00:00.123456Z"));
    }

    @Test
    void append_linksTheRecordToTheHead() {
        AuditRecord first = AuditRecord.append(ChainHead.GENESIS, TestEvents.event(UUID.randomUUID()), RECORDED_AT);
        AuditRecord second = AuditRecord.append(first.asHead(), TestEvents.event(UUID.randomUUID()), RECORDED_AT);

        assertThat(first.sequenceNumber()).isEqualTo(1);
        assertThat(first.previousHash()).isEqualTo(ChainHash.GENESIS);
        assertThat(second.sequenceNumber()).isEqualTo(2);
        assertThat(second.previousHash()).isEqualTo(first.hash());
        assertThat(second.asHead()).isEqualTo(new ChainHead(2, second.hash()));
        assertThat(second.hashMatchesContent()).isTrue();
    }

    /** The stored copy of recordedAt has microseconds only; the hash must be computed over that copy. */
    @Test
    void append_hashesTheRecordedTimeAsItWillBeStored() {
        AuditRecord record = AuditRecord.append(ChainHead.GENESIS, TestEvents.event(UUID.randomUUID()),
                Instant.parse("2026-12-04T10:00:00.000001999Z"));

        AuditRecord stored = new AuditRecord(record.sequenceNumber(), record.event(),
                Instant.parse("2026-12-04T10:00:00.000001Z"), record.previousHash(), record.hash());

        assertThat(stored.hashMatchesContent()).isTrue();
    }

    @Test
    void record_detectsChangedContent() {
        AuditRecord record = AuditRecord.append(ChainHead.GENESIS, TestEvents.event(UUID.randomUUID()), RECORDED_AT);
        AuditedEvent changed = new AuditedEvent(record.event().eventId(), record.event().eventType(),
                record.event().schemaVersion(), record.event().topic(), record.event().occurredAt(),
                record.event().correlationId(), record.event().actorUserId(), "{}");

        AuditRecord tampered = new AuditRecord(record.sequenceNumber(), changed, record.recordedAt(),
                record.previousHash(), record.hash());

        assertThat(tampered.hashMatchesContent()).isFalse();
        assertThatIllegalArgumentException().isThrownBy(() -> new AuditRecord(0, changed, RECORDED_AT,
                ChainHash.GENESIS, ChainHash.GENESIS));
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
