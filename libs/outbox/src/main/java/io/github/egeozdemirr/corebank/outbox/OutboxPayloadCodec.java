package io.github.egeozdemirr.corebank.outbox;

import java.util.Objects;
import java.util.UUID;
import java.util.function.BiFunction;

/**
 * How a service stores an event message in its outbox row: encrypted and bound to the row when the message holds
 * personal data (ADR-0014), as is otherwise. The writer encodes, the relay decodes; a row that cannot be decoded fails
 * the relay's round and is never skipped (ADR-0010).
 */
public interface OutboxPayloadCodec {

    /** The bytes stored in {@code outbox_event.payload_ciphertext} for the message of event {@code eventId}. */
    byte[] encode(String message, UUID eventId);

    /** The message stored for event {@code eventId}; throws if the bytes do not belong to that row. */
    String decode(byte[] stored, UUID eventId);

    /** A codec of the given functions, typically a field cipher's, bound to the outbox's payload column. */
    static OutboxPayloadCodec of(BiFunction<String, UUID, byte[]> encode, BiFunction<byte[], UUID, String> decode) {
        Objects.requireNonNull(encode, "encode");
        Objects.requireNonNull(decode, "decode");
        return new OutboxPayloadCodec() {

            @Override
            public byte[] encode(String message, UUID eventId) {
                return encode.apply(message, eventId);
            }

            @Override
            public String decode(byte[] stored, UUID eventId) {
                return decode.apply(stored, eventId);
            }
        };
    }
}
