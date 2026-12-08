package io.github.egeozdemirr.corebank.account.infrastructure.crypto;

import io.github.egeozdemirr.corebank.crypto.EncryptedColumn;

/**
 * Every column of this service that holds ciphertext (ADR-0014). The ciphertext of a value is bound to its table,
 * column and row: decrypting it under another column or row fails, so a value cannot be copied to another row or
 * column without the key.
 */
public enum ProtectedColumn implements EncryptedColumn {

    ACCOUNT_HOLDER_NAME("account", "holder_name"),
    ACCOUNT_HOLDER_TCKN("account", "holder_tckn"),
    OUTBOX_EVENT_PAYLOAD("outbox_event", "payload");

    private final String table;
    private final String column;

    ProtectedColumn(String table, String column) {
        this.table = table;
        this.column = column;
    }

    @Override
    public String table() {
        return table;
    }

    @Override
    public String column() {
        return column;
    }

    @Override
    public String toString() {
        return table + "." + column;
    }
}
