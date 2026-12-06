package io.github.egeozdemirr.corebank.transfer.infrastructure.crypto;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Every place this service stores ciphertext (ADR-0014). The ciphertext of a value is bound to its table, column and
 * row: decrypting it under another column or row fails, so a value cannot be copied to another row or column without
 * the key. An idempotency record is bound to its Redis key the same way.
 */
public enum ProtectedColumn {

    TRANSFER_SOURCE_IBAN("transfer", "source_iban"),
    TRANSFER_TARGET_IBAN("transfer", "target_iban"),
    TRANSFER_BENEFICIARY_NAME("transfer", "beneficiary_name"),
    OUTBOX_EVENT_PAYLOAD("outbox_event", "payload"),
    /** The stored request fingerprint and response of an idempotency record in Redis (ADR-0006). */
    IDEMPOTENCY_RECORD("redis", "idempotency_record");

    private final String table;
    private final String column;

    ProtectedColumn(String table, String column) {
        this.table = table;
        this.column = column;
    }

    /** The associated data that binds a ciphertext to this column of the row {@code rowKey}. */
    byte[] associatedData(String rowKey) {
        Objects.requireNonNull(rowKey, "rowKey");
        return (table + "." + column + ":" + rowKey).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public String toString() {
        return table + "." + column;
    }
}
