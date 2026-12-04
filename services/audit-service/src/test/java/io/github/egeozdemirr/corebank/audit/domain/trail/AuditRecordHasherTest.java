package io.github.egeozdemirr.corebank.audit.domain.trail;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class AuditRecordHasherTest {

    private static final UUID EVENT_ID = UUID.fromString("3f2b8c1e-5d4a-4e7b-9c6d-0a1b2c3d4e5f");
    private static final String PAYLOAD = "{\"eventId\":\"3f2b8c1e-5d4a-4e7b-9c6d-0a1b2c3d4e5f\","
            + "\"note\":\"Ödeme açıklaması ğüşıöç\"}";
    private static final AuditedEvent EVENT = new AuditedEvent(EVENT_ID, "TransferPosted", 1,
            "banking.transfers.posted.v1", Instant.parse("2026-12-04T09:15:30.123456Z"), "corr-test-vector",
            "system:posting-recovery", PAYLOAD);
    private static final Instant RECORDED_AT = Instant.parse("2026-12-04T09:15:31.000001Z");

    /**
     * Expected values were computed outside Java, by a separate implementation of the layout in ADR-0011 (Python
     * hashlib and struct). The payload has non-ASCII characters, so a length counted in characters instead of UTF-8
     * bytes would not match.
     */
    private static final String FIRST_RECORD_HASH = "afe40f6a88813fbf2813e8502ba8c074281d1fd6db5217f946f205f4dfe624f5";
    private static final String SECOND_RECORD_HASH = "7e19a34f593a7312de7ae23fa4dd5c9ec0ba0e16486eb86f3c7af33660742aa0";

    @Test
    void hash_matchesTheFixedTestVector() {
        ChainHash first = AuditRecordHasher.hash(1, EVENT, RECORDED_AT, ChainHash.GENESIS);
        ChainHash second = AuditRecordHasher.hash(2, EVENT, RECORDED_AT, first);

        assertThat(first.hex()).isEqualTo(FIRST_RECORD_HASH);
        assertThat(second.hex()).isEqualTo(SECOND_RECORD_HASH);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("singleFieldChanges")
    void hash_changesWhenAnyFieldChanges(String field, UnaryOperator<AuditedEvent> change) {
        ChainHash original = AuditRecordHasher.hash(1, EVENT, RECORDED_AT, ChainHash.GENESIS);

        assertThat(AuditRecordHasher.hash(1, change.apply(EVENT), RECORDED_AT, ChainHash.GENESIS))
                .isNotEqualTo(original);
    }

    @Test
    void hash_changesWithTheChainPosition() {
        ChainHash original = AuditRecordHasher.hash(1, EVENT, RECORDED_AT, ChainHash.GENESIS);

        assertThat(AuditRecordHasher.hash(2, EVENT, RECORDED_AT, ChainHash.GENESIS)).isNotEqualTo(original);
        assertThat(AuditRecordHasher.hash(1, EVENT, RECORDED_AT.plusNanos(1_000), ChainHash.GENESIS))
                .isNotEqualTo(original);
        assertThat(AuditRecordHasher.hash(1, EVENT, RECORDED_AT, original)).isNotEqualTo(original);
    }

    /** Without length prefixes "ab" + "c" and "a" + "bc" would hash the same bytes. */
    @Test
    void hash_keepsFieldBoundaries() {
        AuditedEvent splitEarly = withCorrelationAndActor("a", "bc");
        AuditedEvent splitLate = withCorrelationAndActor("ab", "c");

        assertThat(AuditRecordHasher.hash(1, splitEarly, RECORDED_AT, ChainHash.GENESIS))
                .isNotEqualTo(AuditRecordHasher.hash(1, splitLate, RECORDED_AT, ChainHash.GENESIS));
    }

    static Stream<Arguments> singleFieldChanges() {
        return Stream.of(
                Arguments.of("eventId", change(event -> new AuditedEvent(UUID.randomUUID(), event.eventType(),
                        event.schemaVersion(), event.topic(), event.occurredAt(), event.correlationId(),
                        event.actorUserId(), event.payload()))),
                Arguments.of("eventType", change(event -> new AuditedEvent(event.eventId(), "TransferFailed",
                        event.schemaVersion(), event.topic(), event.occurredAt(), event.correlationId(),
                        event.actorUserId(), event.payload()))),
                Arguments.of("schemaVersion", change(event -> new AuditedEvent(event.eventId(), event.eventType(),
                        2, event.topic(), event.occurredAt(), event.correlationId(), event.actorUserId(),
                        event.payload()))),
                Arguments.of("topic", change(event -> new AuditedEvent(event.eventId(), event.eventType(),
                        event.schemaVersion(), "banking.transfers.failed.v1", event.occurredAt(),
                        event.correlationId(), event.actorUserId(), event.payload()))),
                Arguments.of("occurredAt", change(event -> new AuditedEvent(event.eventId(), event.eventType(),
                        event.schemaVersion(), event.topic(), event.occurredAt().plusNanos(1_000),
                        event.correlationId(), event.actorUserId(), event.payload()))),
                Arguments.of("correlationId", change(event -> new AuditedEvent(event.eventId(), event.eventType(),
                        event.schemaVersion(), event.topic(), event.occurredAt(), "other", event.actorUserId(),
                        event.payload()))),
                Arguments.of("actorUserId", change(event -> new AuditedEvent(event.eventId(), event.eventType(),
                        event.schemaVersion(), event.topic(), event.occurredAt(), event.correlationId(), "checker-1",
                        event.payload()))),
                Arguments.of("payload", change(event -> new AuditedEvent(event.eventId(), event.eventType(),
                        event.schemaVersion(), event.topic(), event.occurredAt(), event.correlationId(),
                        event.actorUserId(), event.payload().replace("ğ", "g")))));
    }

    private static UnaryOperator<AuditedEvent> change(UnaryOperator<AuditedEvent> change) {
        return change;
    }

    private static AuditedEvent withCorrelationAndActor(String correlationId, String actorUserId) {
        return new AuditedEvent(EVENT_ID, EVENT.eventType(), EVENT.schemaVersion(), EVENT.topic(),
                EVENT.occurredAt(), correlationId, actorUserId, PAYLOAD);
    }
}
