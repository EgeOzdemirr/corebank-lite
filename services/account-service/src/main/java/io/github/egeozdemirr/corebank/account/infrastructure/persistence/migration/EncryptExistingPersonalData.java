package io.github.egeozdemirr.corebank.account.infrastructure.persistence.migration;

import io.github.egeozdemirr.corebank.account.infrastructure.crypto.BlindIndex;
import io.github.egeozdemirr.corebank.account.infrastructure.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.account.infrastructure.crypto.ProtectedColumn;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.UUID;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.migration.Context;
import org.flywaydb.core.api.migration.JavaMigration;
import org.springframework.stereotype.Component;

/**
 * Version 9: encrypts the personal data of rows written before V8 (ADR-0014), between V8, which adds the ciphertext
 * columns, and V10, which drops the plaintext ones. It needs the service's keys, so it is a Spring bean that Spring
 * Boot hands to Flyway; a Java migration cannot be written in SQL. Rows that already have ciphertext are left alone,
 * and everything runs in Flyway's transaction for this version.
 */
@Component
class EncryptExistingPersonalData implements JavaMigration {

    private static final MigrationVersion VERSION = MigrationVersion.fromVersion("9");
    private static final String DESCRIPTION = "encrypt existing personal data";

    private static final String ACCOUNTS = """
            SELECT id, holder_name, holder_tckn FROM account WHERE holder_name_ciphertext IS NULL
            """;
    private static final String ENCRYPT_ACCOUNT = """
            UPDATE account
               SET holder_name_ciphertext = ?, holder_tckn_ciphertext = ?, holder_tckn_index = ?
             WHERE id = ?
            """;
    private static final String OUTBOX_EVENTS = """
            SELECT id, payload::text AS payload FROM outbox_event WHERE payload_ciphertext IS NULL
            """;
    private static final String ENCRYPT_OUTBOX_EVENT = """
            UPDATE outbox_event SET payload_ciphertext = ? WHERE id = ?
            """;

    /** Positions of the parameters in {@link #ENCRYPT_ACCOUNT} and {@link #ENCRYPT_OUTBOX_EVENT}. */
    private static final int HOLDER_NAME = 1;
    private static final int HOLDER_TCKN = 2;
    private static final int HOLDER_TCKN_INDEX = 3;
    private static final int ACCOUNT_ID = 4;
    private static final int PAYLOAD = 1;
    private static final int OUTBOX_EVENT_ID = 2;

    private final FieldCipher cipher;
    private final BlindIndex tcknIndex;

    EncryptExistingPersonalData(FieldCipher cipher, BlindIndex tcknIndex) {
        this.cipher = cipher;
        this.tcknIndex = tcknIndex;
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
        encryptAccounts(context.getConnection());
        encryptOutboxEvents(context.getConnection());
    }

    private void encryptAccounts(Connection connection) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(ACCOUNTS);
             PreparedStatement update = connection.prepareStatement(ENCRYPT_ACCOUNT);
             ResultSet rows = select.executeQuery()) {
            while (rows.next()) {
                UUID id = rows.getObject("id", UUID.class);
                update.setBytes(HOLDER_NAME, cipher.encrypt(rows.getString("holder_name"),
                        ProtectedColumn.ACCOUNT_HOLDER_NAME, id));
                String tckn = rows.getString("holder_tckn");
                if (tckn == null) {
                    update.setNull(HOLDER_TCKN, Types.BINARY);
                    update.setNull(HOLDER_TCKN_INDEX, Types.BINARY);
                } else {
                    update.setBytes(HOLDER_TCKN, cipher.encrypt(tckn, ProtectedColumn.ACCOUNT_HOLDER_TCKN, id));
                    update.setBytes(HOLDER_TCKN_INDEX, tcknIndex.of(tckn));
                }
                update.setObject(ACCOUNT_ID, id);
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
