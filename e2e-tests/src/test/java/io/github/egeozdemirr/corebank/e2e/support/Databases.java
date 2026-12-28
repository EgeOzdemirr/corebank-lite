package io.github.egeozdemirr.corebank.e2e.support;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;

/** Plain JDBC into the services' databases, for what the services deliberately offer no API for. */
public final class Databases {

    private final UnaryOperator<String> urlOfDatabase;
    private final String user;
    private final String password;

    Databases(UnaryOperator<String> urlOfDatabase, String user, String password) {
        this.urlOfDatabase = urlOfDatabase;
        this.user = user;
        this.password = password;
    }

    /**
     * The audit trail's records of the events the given requests caused, in chain order, which is their order of
     * arrival: across topics, compare {@code occurred_at} instead ({@link AuditRecords}). Records are found by
     * correlation id: their messages are encrypted (ADR-0014), so the ids inside them cannot be searched. Jobs that
     * finish a transfer later use the correlation id of the request that created it (ADR-0008).
     */
    public List<Map<String, Object>> auditRecordsOfCorrelations(String... correlationIds) {
        String placeholders = String.join(", ", Collections.nCopies(correlationIds.length, "?"));
        return query(CorebankEnvironment.AUDIT_DATABASE, """
                SELECT sequence_number, event_type, actor_user_id, occurred_at, hash_format, payload, payload_ciphertext
                FROM audit_record WHERE correlation_id IN (%s) ORDER BY sequence_number"""
                .formatted(placeholders), correlationIds);
    }

    /**
     * The audit trail's records of one consent's events, in chain order. They are found through open-banking-service's
     * outbox, whose rows name the consent and the event id: the expiry job's events have a correlation id of their own.
     */
    public List<Map<String, Object>> auditRecordsOfConsent(String consentId) {
        return auditRecordsOfOpenBanking(consentId);
    }

    /** The audit trail's records of one payment's events, in chain order, found as a consent's are. */
    public List<Map<String, Object>> auditRecordsOfPayment(String paymentId) {
        return auditRecordsOfOpenBanking(paymentId);
    }

    /**
     * Whether open-banking-service still holds a payment's payee: its IBAN and name, encrypted, are erased once the
     * payment is final (ADR-0026, ADR-0014).
     */
    public boolean paymentKeepsItsPayee(String paymentId) {
        List<Map<String, Object>> rows = query(CorebankEnvironment.OPEN_BANKING_DATABASE, """
                SELECT creditor_iban IS NOT NULL OR creditor_name IS NOT NULL AS kept
                FROM payment WHERE id = ?::uuid""", paymentId);
        if (rows.size() != 1) {
            throw new IllegalStateException("No payment " + paymentId);
        }
        return (Boolean) rows.getFirst().get("kept");
    }

    private List<Map<String, Object>> auditRecordsOfOpenBanking(String aggregateId) {
        String[] eventIds = query(CorebankEnvironment.OPEN_BANKING_DATABASE,
                "SELECT id::text AS id FROM outbox_event WHERE aggregate_id = ?::uuid", aggregateId).stream()
                .map(row -> (String) row.get("id")).toArray(String[]::new);
        if (eventIds.length == 0) {
            return List.of();
        }
        String placeholders = String.join(", ", Collections.nCopies(eventIds.length, "?::uuid"));
        return query(CorebankEnvironment.AUDIT_DATABASE, """
                SELECT sequence_number, event_type, actor_user_id, occurred_at, correlation_id
                FROM audit_record WHERE event_id IN (%s) ORDER BY sequence_number""".formatted(placeholders),
                eventIds);
    }

    /** aml-monitor's kept parties of one alerted transfer (ADR-0030): the state and the stored, encrypted values. */
    public List<Map<String, Object>> alertPartiesOfTransfer(String transferId) {
        return query(CorebankEnvironment.AML_DATABASE, """
                SELECT state, source_iban_hash, target_iban_hash, source_iban, target_iban, beneficiary_name
                FROM aml_alert_party WHERE transfer_id = ?::uuid""", transferId);
    }

    public List<Map<String, Object>> notificationsOfTransfer(String transferId) {
        return query(CorebankEnvironment.NOTIFICATION_DATABASE, """
                SELECT template, channel, recipient_role, recipient_account_id::text AS recipient_account_id
                FROM notification WHERE transfer_id = ?::uuid""", transferId);
    }

    /** What itgc-controls keeps of a transfer or a reversal: who asked for it and who checked it (ADR-0033). */
    public List<Map<String, Object>> testedDecision(String transferOrReversalId) {
        return query(CorebankEnvironment.ITGC_DATABASE, """
                SELECT kind, requested_by, checked_by, approval_required, approval_policy_version
                FROM tested_transfer_decision WHERE decision_id = ?::uuid""", transferOrReversalId);
    }

    /** The actions of a case's steps as itgc-controls read them, in order. */
    public List<Map<String, Object>> testedCaseSteps(String caseId) {
        return query(CorebankEnvironment.ITGC_DATABASE, """
                SELECT action, actor FROM tested_case_step WHERE case_id = ?::uuid ORDER BY step_number""", caseId);
    }

    /** A line of the audit trail's index by subject, its hash in hexadecimal digits. */
    public record IndexLine(int generation, String subjectTag, long sequenceNumber) {
    }

    /**
     * Takes the oldest record's line out of the index in use, as somebody would who wants a record not to be found.
     * Empty if no record is about anything yet.
     */
    public Optional<IndexLine> hideFirstLineOfAuditIndex() {
        AtomicReference<IndexLine> hidden = new AtomicReference<>();
        execute(CorebankEnvironment.AUDIT_DATABASE, connection -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET session_replication_role = replica");
                try (ResultSet line = statement.executeQuery("""
                        DELETE FROM audit_record_subject
                        WHERE (generation, subject_tag, sequence_number) IN (
                            SELECT generation, subject_tag, sequence_number
                            FROM audit_record_subject JOIN audit_subject_generation USING (generation)
                            WHERE activated_at IS NOT NULL AND retired_at IS NULL
                            ORDER BY sequence_number LIMIT 1)
                        RETURNING generation, encode(subject_tag, 'hex'), sequence_number""")) {
                    if (line.next()) {
                        hidden.set(new IndexLine(line.getInt(1), line.getString(2), line.getLong(3)));
                    }
                }
            }
        });
        return Optional.ofNullable(hidden.get());
    }

    public void putBack(IndexLine line) {
        execute(CorebankEnvironment.AUDIT_DATABASE, connection -> {
            try (PreparedStatement insert = connection.prepareStatement("""
                    INSERT INTO audit_record_subject (generation, subject_tag, sequence_number)
                    VALUES (?, decode(?, 'hex'), ?)""")) {
                insert.setInt(1, line.generation());
                insert.setString(2, line.subjectTag());
                insert.setLong(3, line.sequenceNumber());
                insert.executeUpdate();
            }
        });
    }

    /**
     * Changes an audit record's encrypted message behind the application's back, as someone with database superuser
     * rights could: the triggers that refuse updates are switched off for this session only (ADR-0011). One bit of
     * the ciphertext is flipped, so calling it again restores the record.
     */
    public void flipAuditCiphertextBit(long sequenceNumber) {
        execute(CorebankEnvironment.AUDIT_DATABASE, connection -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET session_replication_role = replica");
            }
            try (PreparedStatement update = connection.prepareStatement("""
                    UPDATE audit_record
                       SET payload_ciphertext = set_byte(payload_ciphertext, 10, get_byte(payload_ciphertext, 10) # 1)
                     WHERE sequence_number = ?""")) {
                update.setLong(1, sequenceNumber);
                if (update.executeUpdate() != 1) {
                    throw new IllegalStateException("No audit record " + sequenceNumber);
                }
            }
        });
    }

    /**
     * Closes an account in account-service's database: P1 has no API for closing accounts, and open banking must
     * notice a closing whichever way it happens (ADR-0026). The ledger is not touched.
     */
    public void closeAccount(String accountId) {
        execute(CorebankEnvironment.ACCOUNT_DATABASE, connection -> {
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE account SET status = 'CLOSED' WHERE id = ?::uuid")) {
                update.setString(1, accountId);
                if (update.executeUpdate() != 1) {
                    throw new IllegalStateException("No account " + accountId);
                }
            }
        });
    }

    private List<Map<String, Object>> query(String database, String sql, String... parameters) {
        List<Map<String, Object>> rows = new ArrayList<>();
        execute(database, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                for (int index = 0; index < parameters.length; index++) {
                    statement.setString(index + 1, parameters[index]);
                }
                try (ResultSet result = statement.executeQuery()) {
                    int columns = result.getMetaData().getColumnCount();
                    while (result.next()) {
                        Map<String, Object> row = new LinkedHashMap<>();
                        for (int column = 1; column <= columns; column++) {
                            row.put(result.getMetaData().getColumnLabel(column), result.getObject(column));
                        }
                        rows.add(row);
                    }
                }
            }
        });
        return rows;
    }

    private void execute(String database, SqlWork work) {
        try (Connection connection = DriverManager.getConnection(urlOfDatabase.apply(database), user, password)) {
            work.run(connection);
        } catch (SQLException exception) {
            throw new IllegalStateException("Database access failed: " + database, exception);
        }
    }

    @FunctionalInterface
    private interface SqlWork {
        void run(Connection connection) throws SQLException;
    }
}
