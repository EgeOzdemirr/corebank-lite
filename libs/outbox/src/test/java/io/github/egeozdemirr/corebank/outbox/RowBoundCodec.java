package io.github.egeozdemirr.corebank.outbox;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Stores the message after its row's event id and refuses bytes stored for another row, the way the services'
 * encryption binds a ciphertext to its row (ADR-0014). The error names the row, never the contents.
 */
final class RowBoundCodec implements OutboxPayloadCodec {

    private static final String SEPARATOR = "|";

    @Override
    public byte[] encode(String message, UUID eventId) {
        return (eventId + SEPARATOR + message).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public String decode(byte[] stored, UUID eventId) {
        String text = new String(stored, StandardCharsets.UTF_8);
        String prefix = eventId + SEPARATOR;
        if (!text.startsWith(prefix)) {
            throw new IllegalStateException("outbox_event.payload of row " + eventId + " belongs to another row");
        }
        return text.substring(prefix.length());
    }
}
