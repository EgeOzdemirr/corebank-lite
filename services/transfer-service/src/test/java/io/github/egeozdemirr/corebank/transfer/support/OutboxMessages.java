package io.github.egeozdemirr.corebank.transfer.support;

import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.ProtectedColumn;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Reads the event messages of the outbox table as the relay does: the stored ciphertext, decrypted with the row's id
 * (ADR-0014).
 */
public final class OutboxMessages {

    private final JdbcClient jdbcClient;
    private final FieldCipher cipher;

    public OutboxMessages(JdbcClient jdbcClient, FieldCipher cipher) {
        this.jdbcClient = jdbcClient;
        this.cipher = cipher;
    }

    /** The decrypted message of the transfer's single event of this type. */
    public String single(UUID transferId, String eventType) {
        Map<String, Object> row = jdbcClient.sql("""
                        SELECT id, payload_ciphertext FROM outbox_event
                         WHERE aggregate_id = :id AND event_type = :type
                        """)
                .param("id", transferId).param("type", eventType).query().singleRow();
        return decrypt(row);
    }

    /**
     * The transfer's outbox rows in publishing order, each with its decrypted message under {@code payload} and the
     * stored bytes under {@code payload_ciphertext}.
     */
    public List<Map<String, Object>> rowsOf(UUID transferId) {
        return jdbcClient.sql("""
                        SELECT id, event_type, topic, partition_key, payload_ciphertext
                          FROM outbox_event WHERE aggregate_id = :id ORDER BY occurred_at, event_type DESC
                        """)
                .param("id", transferId).query().listOfRows().stream()
                .map(row -> {
                    Map<String, Object> withMessage = new HashMap<>(row);
                    withMessage.put("payload", decrypt(row));
                    return withMessage;
                })
                .toList();
    }

    private String decrypt(Map<String, Object> row) {
        return cipher.decrypt((byte[]) row.get("payload_ciphertext"), ProtectedColumn.OUTBOX_EVENT_PAYLOAD,
                (UUID) row.get("id"));
    }
}
