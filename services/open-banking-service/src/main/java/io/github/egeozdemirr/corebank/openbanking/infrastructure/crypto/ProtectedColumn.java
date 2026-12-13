package io.github.egeozdemirr.corebank.openbanking.infrastructure.crypto;

import io.github.egeozdemirr.corebank.crypto.EncryptedColumn;

/**
 * Every place this service stores ciphertext (ADR-0014): the payee of a payment, kept until the payment is final
 * (ADR-0026). The ciphertext is bound to its column and to the payment's id: decrypting it under another column or
 * payment fails, so a payee cannot be copied to another payment without the key.
 */
public enum ProtectedColumn implements EncryptedColumn {
    PAYMENT_CREDITOR_IBAN("creditor_iban"),
    PAYMENT_CREDITOR_NAME("creditor_name");

    private static final String PAYMENT_TABLE = "payment";

    private final String columnName;

    ProtectedColumn(String columnName) {
        this.columnName = columnName;
    }

    @Override
    public String table() {
        return PAYMENT_TABLE;
    }

    @Override
    public String column() {
        return columnName;
    }

    @Override
    public String toString() {
        return PAYMENT_TABLE + "." + columnName;
    }
}
