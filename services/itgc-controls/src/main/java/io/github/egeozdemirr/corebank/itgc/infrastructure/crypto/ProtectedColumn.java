package io.github.egeozdemirr.corebank.itgc.infrastructure.crypto;

import io.github.egeozdemirr.corebank.crypto.EncryptedColumn;

/**
 * Every place this service stores ciphertext: only the keys of its evidence packs (ADR-0034). The ciphertext is bound
 * to its table, its column and the pack's id, so one pack's key cannot be passed off as another's.
 */
public enum ProtectedColumn implements EncryptedColumn {

    EVIDENCE_KEY("itgc_evidence_key", "encrypted_key");

    private final String tableName;
    private final String columnName;

    ProtectedColumn(String tableName, String columnName) {
        this.tableName = tableName;
        this.columnName = columnName;
    }

    @Override
    public String table() {
        return tableName;
    }

    @Override
    public String column() {
        return columnName;
    }

    @Override
    public String toString() {
        return tableName + "." + columnName;
    }
}
