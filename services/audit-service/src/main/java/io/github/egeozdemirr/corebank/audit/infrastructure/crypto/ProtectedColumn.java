package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/**
 * Every place this service stores ciphertext (ADR-0014). The ciphertext of a value is bound to its table, column and
 * row: decrypting it under another column or row fails, so a value cannot be copied to another row or column without
 * the key. An audit record's message is bound to its event id, the record's identity outside the chain.
 */
public enum ProtectedColumn {

    AUDIT_RECORD_PAYLOAD("audit_record", "payload");

    private final String table;
    private final String column;

    ProtectedColumn(String table, String column) {
        this.table = table;
        this.column = column;
    }

    /** The associated data that binds a ciphertext to this column of the row {@code rowId}. */
    byte[] associatedData(UUID rowId) {
        Objects.requireNonNull(rowId, "rowId");
        return (table + "." + column + ":" + rowId).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public String toString() {
        return table + "." + column;
    }
}
