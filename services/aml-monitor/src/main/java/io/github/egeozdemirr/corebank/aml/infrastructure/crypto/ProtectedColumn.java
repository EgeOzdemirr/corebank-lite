package io.github.egeozdemirr.corebank.aml.infrastructure.crypto;

import io.github.egeozdemirr.corebank.crypto.EncryptedColumn;

/**
 * Every place this service stores ciphertext (ADR-0030): the parties of a transfer, held for a short time and kept when
 * an alert names the transfer, the note of a sanctions whitelist entry, the account holders to screen again (ADR-0031),
 * the notes of dismissals and cases (ADR-0032), and the keys of evidence packs (ADR-0034). The ciphertext is bound to
 * its table, its column and the row's id, so a value cannot be moved to another column or row without the key: keeping
 * held parties decrypts and encrypts them again.
 */
public enum ProtectedColumn implements EncryptedColumn {
    HELD_SOURCE_IBAN(Tables.HELD, "source_iban"),
    HELD_TARGET_IBAN(Tables.HELD, "target_iban"),
    HELD_BENEFICIARY_NAME(Tables.HELD, "beneficiary_name"),
    ALERT_SOURCE_IBAN(Tables.ALERT, "source_iban"),
    ALERT_TARGET_IBAN(Tables.ALERT, "target_iban"),
    ALERT_BENEFICIARY_NAME(Tables.ALERT, "beneficiary_name"),
    WHITELIST_NOTE(Tables.WHITELIST, "note"),
    SCREENED_HOLDER_NAME(Tables.SCREENED, "holder_name"),
    DISMISSAL_NOTE(Tables.DISMISSAL, "note"),
    CASE_STEP_NOTE(Tables.CASE_STEP, "note"),
    EVIDENCE_PARTIES_KEY(Tables.EVIDENCE_KEYS, "encrypted_key"),
    EVIDENCE_NOTES_KEY(Tables.EVIDENCE_NOTES_KEYS, "encrypted_key");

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

    /** An enum constant's arguments cannot name its own static fields. */
    private static final class Tables {
        static final String HELD = "held_transfer_party";
        static final String ALERT = "aml_alert_party";
        static final String WHITELIST = "sanctions_whitelist";
        static final String SCREENED = "screened_party";
        static final String DISMISSAL = "aml_alert_dismissal";
        static final String CASE_STEP = "aml_case_step";
        static final String EVIDENCE_KEYS = "aml_evidence_key";
        static final String EVIDENCE_NOTES_KEYS = "aml_evidence_notes_key";
    }
}
