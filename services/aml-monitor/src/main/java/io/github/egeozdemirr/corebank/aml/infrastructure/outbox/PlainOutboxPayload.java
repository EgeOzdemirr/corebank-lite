package io.github.egeozdemirr.corebank.aml.infrastructure.outbox;

import io.github.egeozdemirr.corebank.outbox.OutboxPayloadCodec;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Stores outbox messages as plain UTF-8. The whitelist's events and the alerts of a re-screening hold identifiers,
 * numbers and codes only, never a name or an analyst's note (ADR-0031), so there is nothing to encrypt.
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
