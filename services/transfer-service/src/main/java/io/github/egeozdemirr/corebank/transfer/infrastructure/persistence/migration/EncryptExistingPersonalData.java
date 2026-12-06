package io.github.egeozdemirr.corebank.transfer.infrastructure.persistence.migration;

import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.ProtectedColumn;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.migration.Context;
import org.flywaydb.core.api.migration.JavaMigration;
import org.springframework.stereotype.Component;

/**
 * Version 7: encrypts the personal data of rows written before V6 (ADR-0014), between V6, which adds the ciphertext
 * columns, and V8, which drops the plaintext ones. It needs the service's keys, so it is a Spring bean that Spring
 * Boot hands to Flyway; a Java migration cannot be written in SQL. Rows that already have ciphertext are left alone,
 * and everything runs in Flyway's transaction for this version.
 */
@Component
class EncryptExistingPersonalData implements JavaMigration {

    private static final MigrationVersion VERSION = MigrationVersion.fromVersion("7");
    private static final String DESCRIPTION = "encrypt existing personal data";

    private static final String TRANSFERS = """
            SELECT id, source_iban, target_iban, beneficiary_name FROM transfer WHERE source_iban_ciphertext IS NULL
            """;
    private static final String ENCRYPT_TRANSFER = """
            UPDATE transfer
               SET source_iban_ciphertext = ?, target_iban_ciphertext = ?, beneficiary_name_ciphertext = ?
             WHERE id = ?
            """;
    private static final String OUTBOX_EVENTS = """
            SELECT id, payload::text AS payload FROM outbox_event WHERE payload_ciphertext IS NULL
            """;
    private static final String ENCRYPT_OUTBOX_EVENT = """
            UPDATE outbox_event SET payload_ciphertext = ? WHERE id = ?
            """;

    /** Positions of the parameters in {@link #ENCRYPT_TRANSFER} and {@link #ENCRYPT_OUTBOX_EVENT}. */
    private static final int SOURCE_IBAN = 1;
    private static final int TARGET_IBAN = 2;
    private static final int BENEFICIARY_NAME = 3;
    private static final int TRANSFER_ID = 4;
    private static final int PAYLOAD = 1;
    private static final int OUTBOX_EVENT_ID = 2;

    private final FieldCipher cipher;

    EncryptExistingPersonalData(FieldCipher cipher) {
        this.cipher = cipher;
    }

    @Override
    public MigrationVersion getVersion() {
        return VERSION;
    }

    @Override
    public String getDescription() {
        return DESCRIPTION;
    }

    /** No checksum: the class is not a file Flyway could compare, and its outcome depends on the keys. */
    @Override
    public Integer getChecksum() {
        return null;
    }

    @Override
    public boolean canExecuteInTransaction() {
        return true;
    }

    @Override
    public void migrate(Context context) throws SQLException {
        // Flyway owns the connection and its transaction; closing it here would end the migration.
        encryptTransfers(context.getConnection());
        encryptOutboxEvents(context.getConnection());
    }

    private void encryptTransfers(Connection connection) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(TRANSFERS);
             PreparedStatement update = connection.prepareStatement(ENCRYPT_TRANSFER);
             ResultSet rows = select.executeQuery()) {
            while (rows.next()) {
                UUID id = rows.getObject("id", UUID.class);
                update.setBytes(SOURCE_IBAN, cipher.encrypt(rows.getString("source_iban"),
                        ProtectedColumn.TRANSFER_SOURCE_IBAN, id));
                update.setBytes(TARGET_IBAN, cipher.encrypt(rows.getString("target_iban"),
                        ProtectedColumn.TRANSFER_TARGET_IBAN, id));
                update.setBytes(BENEFICIARY_NAME, cipher.encrypt(rows.getString("beneficiary_name"),
                        ProtectedColumn.TRANSFER_BENEFICIARY_NAME, id));
                update.setObject(TRANSFER_ID, id);
                update.addBatch();
            }
            update.executeBatch();
        }
    }

    private void encryptOutboxEvents(Connection connection) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(OUTBOX_EVENTS);
             PreparedStatement update = connection.prepareStatement(ENCRYPT_OUTBOX_EVENT);
             ResultSet rows = select.executeQuery()) {
            while (rows.next()) {
                UUID id = rows.getObject("id", UUID.class);
                update.setBytes(PAYLOAD, cipher.encrypt(rows.getString("payload"), ProtectedColumn.OUTBOX_EVENT_PAYLOAD,
                        id));
                update.setObject(OUTBOX_EVENT_ID, id);
                update.addBatch();
            }
            update.executeBatch();
        }
    }
}
