package io.github.egeozdemirr.corebank.openbanking.infrastructure.outbox;

import io.github.egeozdemirr.corebank.outbox.OutboxPayloadCodec;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Stores outbox messages as plain UTF-8. Unlike account- and transfer-service, this service's events hold identifiers
 * only, with no personal data to encrypt (ADR-0026); the outbox row is bound to its event by the row's id alone.
 */
@Component
class PlainOutboxPayload implements OutboxPayloadCodec {

    @Override
    public byte[] encode(String message, UUID eventId) {
        return message.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public String decode(byte[] stored, UUID eventId) {
        return new String(stored, StandardCharsets.UTF_8);
    }
}
