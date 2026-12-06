package io.github.egeozdemirr.corebank.account.infrastructure.crypto;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/**
 * Every column of this service that holds ciphertext (ADR-0014). The ciphertext of a value is bound to its table,
 * column and row: decrypting it under another column or row fails, so a value cannot be copied to another row or
 * column without the key.
 */
public enum ProtectedColumn {

    ACCOUNT_HOLDER_NAME("account", "holder_name"),
    ACCOUNT_HOLDER_TCKN("account", "holder_tckn"),
    OUTBOX_EVENT_PAYLOAD("outbox_event", "payload");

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
