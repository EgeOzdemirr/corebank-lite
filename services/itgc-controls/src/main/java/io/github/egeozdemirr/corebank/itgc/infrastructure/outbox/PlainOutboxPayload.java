package io.github.egeozdemirr.corebank.itgc.infrastructure.outbox;

import io.github.egeozdemirr.corebank.outbox.OutboxPayloadCodec;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Stores outbox messages as plain UTF-8: this service's events hold identifiers, versions and counts (ADR-0033). */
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
