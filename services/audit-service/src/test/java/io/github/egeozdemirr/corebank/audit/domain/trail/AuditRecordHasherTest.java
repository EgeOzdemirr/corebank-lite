package io.github.egeozdemirr.corebank.audit.domain.trail;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class AuditRecordHasherTest {

    private static final UUID EVENT_ID = UUID.fromString("3f2b8c1e-5d4a-4e7b-9c6d-0a1b2c3d4e5f");
    private static final EventEnvelope ENVELOPE = new EventEnvelope(EVENT_ID, "TransferPosted", 1,
            "banking.transfers.posted.v1", Instant.parse("2026-12-04T09:15:30.123456Z"), "corr-test-vector",
            "system:posting-recovery");
    private static final String MESSAGE = "{\"eventId\":\"3f2b8c1e-5d4a-4e7b-9c6d-0a1b2c3d4e5f\","
            + "\"note\":\"Ödeme açıklaması ğüşıöç\"}";
    private static final PlaintextPayload PLAINTEXT = new PlaintextPayload(MESSAGE);
    /** A Tink-like ciphertext: version byte, key id 2, then bytes that are not valid UTF-8 text. */
    private static final EncryptedPayload CIPHERTEXT = new EncryptedPayload(ciphertextBytes());
    private static final Instant RECORDED_AT = Instant.parse("2026-12-04T09:15:31.000001Z");

    /**
     * Expected values were computed outside Java, by a separate implementation of the layouts in ADR-0011 and
     * ADR-0014 (Python hashlib and struct). The v1 message has non-ASCII characters, so a length counted in characters
     * instead of UTF-8 bytes would not match; the v2 ciphertext is not valid UTF-8, so bytes turned into text on the
     * way would not match either.
     */
    private static final String V1_FIRST_RECORD_HASH =
            "afe40f6a88813fbf2813e8502ba8c074281d1fd6db5217f946f205f4dfe624f5";
    private static final String V1_SECOND_RECORD_HASH =
            "7e19a34f593a7312de7ae23fa4dd5c9ec0ba0e16486eb86f3c7af33660742aa0";
    private static final String V2_FIRST_RECORD_HASH =
            "5fde59ba5c7e5e54b1583bf6740f8aa23180de889e5da36b9933f740dc7df4f6";
    private static final String V2_SECOND_RECORD_HASH =
            "eef277a8ad381a549f0289c9c04d0568672fa948e8d6ed5248b5815f3bb52026";

    /** Records written before payload encryption must still verify: v1 never changes. */
    @Test
    void plaintextRecord_matchesTheFixedV1TestVector() {
        ChainHash first = AuditRecordHasher.hash(1, ENVELOPE, PLAINTEXT, RECORDED_AT, ChainHash.GENESIS);
        ChainHash second = AuditRecordHasher.hash(2, ENVELOPE, PLAINTEXT, RECORDED_AT, first);

        assertThat(first.hex()).isEqualTo(V1_FIRST_RECORD_HASH);
        assertThat(second.hex()).isEqualTo(V1_SECOND_RECORD_HASH);
    }

    @Test
    void encryptedRecord_matchesTheFixedV2TestVector() {
        ChainHash first = AuditRecordHasher.hash(1, ENVELOPE, CIPHERTEXT, RECORDED_AT, ChainHash.GENESIS);
        ChainHash second = AuditRecordHasher.hash(2, ENVELOPE, CIPHERTEXT, RECORDED_AT, first);

        assertThat(first.hex()).isEqualTo(V2_FIRST_RECORD_HASH);
        assertThat(second.hex()).isEqualTo(V2_SECOND_RECORD_HASH);
    }

    /** The format tag is hashed, so the same bytes read under the other format give another hash. */
    @Test
    void sameMessageBytes_hashDifferentlyUnderEachFormat() {
        EncryptedPayload sameBytes = new EncryptedPayload(MESSAGE.getBytes(StandardCharsets.UTF_8));

        assertThat(AuditRecordHasher.hash(1, ENVELOPE, sameBytes, RECORDED_AT, ChainHash.GENESIS))
                .isNotEqualTo(AuditRecordHasher.hash(1, ENVELOPE, PLAINTEXT, RECORDED_AT, ChainHash.GENESIS));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("singleEnvelopeFieldChanges")
    void hash_changesWhenAnyEnvelopeFieldChanges(String field, UnaryOperator<EventEnvelope> change) {
        for (StoredPayload payload : new StoredPayload[] {PLAINTEXT, CIPHERTEXT}) {
            ChainHash original = AuditRecordHasher.hash(1, ENVELOPE, payload, RECORDED_AT, ChainHash.GENESIS);

            assertThat(AuditRecordHasher.hash(1, change.apply(ENVELOPE), payload, RECORDED_AT, ChainHash.GENESIS))
                    .as(payload.hashFormat().tag()).isNotEqualTo(original);
        }
    }

    @Test
    void hash_changesWhenTheMessageChanges() {
        byte[] changedCiphertext = CIPHERTEXT.ciphertext();
        changedCiphertext[changedCiphertext.length - 1] ^= 1;

        assertThat(AuditRecordHasher.hash(1, ENVELOPE, new PlaintextPayload(MESSAGE.replace("ğ", "g")), RECORDED_AT,
                ChainHash.GENESIS)).isNotEqualTo(AuditRecordHasher.hash(1, ENVELOPE, PLAINTEXT, RECORDED_AT,
                ChainHash.GENESIS));
        assertThat(AuditRecordHasher.hash(1, ENVELOPE, new EncryptedPayload(changedCiphertext), RECORDED_AT,
                ChainHash.GENESIS)).isNotEqualTo(AuditRecordHasher.hash(1, ENVELOPE, CIPHERTEXT, RECORDED_AT,
                ChainHash.GENESIS));
    }

    @Test
    void hash_changesWithTheChainPosition() {
        ChainHash original = AuditRecordHasher.hash(1, ENVELOPE, CIPHERTEXT, RECORDED_AT, ChainHash.GENESIS);

        assertThat(AuditRecordHasher.hash(2, ENVELOPE, CIPHERTEXT, RECORDED_AT, ChainHash.GENESIS))
                .isNotEqualTo(original);
        assertThat(AuditRecordHasher.hash(1, ENVELOPE, CIPHERTEXT, RECORDED_AT.plusNanos(1_000), ChainHash.GENESIS))
                .isNotEqualTo(original);
        assertThat(AuditRecordHasher.hash(1, ENVELOPE, CIPHERTEXT, RECORDED_AT, original)).isNotEqualTo(original);
    }

    /** Without length prefixes "ab" + "c" and "a" + "bc" would hash the same bytes. */
    @Test
    void hash_keepsFieldBoundaries() {
        EventEnvelope splitEarly = withCorrelationAndActor("a", "bc");
        EventEnvelope splitLate = withCorrelationAndActor("ab", "c");

        assertThat(AuditRecordHasher.hash(1, splitEarly, CIPHERTEXT, RECORDED_AT, ChainHash.GENESIS))
                .isNotEqualTo(AuditRecordHasher.hash(1, splitLate, CIPHERTEXT, RECORDED_AT, ChainHash.GENESIS));
    }

    static Stream<Arguments> singleEnvelopeFieldChanges() {
        return Stream.of(
                Arguments.of("eventId", change(envelope -> new EventEnvelope(UUID.randomUUID(),
                        envelope.eventType(), envelope.schemaVersion(), envelope.topic(), envelope.occurredAt(),
                        envelope.correlationId(), envelope.actorUserId()))),
                Arguments.of("eventType", change(envelope -> new EventEnvelope(envelope.eventId(), "TransferFailed",
                        envelope.schemaVersion(), envelope.topic(), envelope.occurredAt(), envelope.correlationId(),
                        envelope.actorUserId()))),
                Arguments.of("schemaVersion", change(envelope -> new EventEnvelope(envelope.eventId(),
                        envelope.eventType(), 2, envelope.topic(), envelope.occurredAt(), envelope.correlationId(),
                        envelope.actorUserId()))),
                Arguments.of("topic", change(envelope -> new EventEnvelope(envelope.eventId(), envelope.eventType(),
                        envelope.schemaVersion(), "banking.transfers.failed.v1", envelope.occurredAt(),
                        envelope.correlationId(), envelope.actorUserId()))),
                Arguments.of("occurredAt", change(envelope -> new EventEnvelope(envelope.eventId(),
                        envelope.eventType(), envelope.schemaVersion(), envelope.topic(),
                        envelope.occurredAt().plusNanos(1_000), envelope.correlationId(), envelope.actorUserId()))),
                Arguments.of("correlationId", change(envelope -> new EventEnvelope(envelope.eventId(),
                        envelope.eventType(), envelope.schemaVersion(), envelope.topic(), envelope.occurredAt(),
                        "other", envelope.actorUserId()))),
                Arguments.of("actorUserId", change(envelope -> new EventEnvelope(envelope.eventId(),
                        envelope.eventType(), envelope.schemaVersion(), envelope.topic(), envelope.occurredAt(),
                        envelope.correlationId(), "checker-1"))));
    }

    private static UnaryOperator<EventEnvelope> change(UnaryOperator<EventEnvelope> change) {
        return change;
    }

    private static EventEnvelope withCorrelationAndActor(String correlationId, String actorUserId) {
        return new EventEnvelope(EVENT_ID, ENVELOPE.eventType(), ENVELOPE.schemaVersion(), ENVELOPE.topic(),
                ENVELOPE.occurredAt(), correlationId, actorUserId);
    }

    private static byte[] ciphertextBytes() {
        byte[] prefix = {0x01, 0x00, 0x00, 0x00, 0x02};
        int bodyLength = 40;
        int firstBodyByte = 0x80;
        byte[] ciphertext = new byte[prefix.length + bodyLength];
        System.arraycopy(prefix, 0, ciphertext, 0, prefix.length);
        IntStream.range(0, bodyLength)
                .forEach(index -> ciphertext[prefix.length + index] = (byte) (firstBodyByte + index));
        return ciphertext;
    }
}
