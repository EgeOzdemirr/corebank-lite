package io.github.egeozdemirr.corebank.e2e.support;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    /** The audit trail's records whose message mentions {@code text} (an account or transfer id), in chain order. */
    public List<Map<String, Object>> auditRecordsMentioning(String text) {
        return query(CorebankEnvironment.AUDIT_DATABASE, """
                SELECT sequence_number, event_type, actor_user_id, payload FROM audit_record
                WHERE strpos(payload, ?) > 0 ORDER BY sequence_number""", text);
    }

    public List<Map<String, Object>> notificationsOfTransfer(String transferId) {
        return query(CorebankEnvironment.NOTIFICATION_DATABASE, """
                SELECT template, channel, recipient_role, recipient_account_id::text AS recipient_account_id
                FROM notification WHERE transfer_id = ?::uuid""", transferId);
    }

    /**
     * Changes an audit record behind the application's back, as someone with database superuser rights could: the
     * triggers that refuse updates are switched off for this session only (ADR-0011).
     */
    public void rewriteAuditPayload(long sequenceNumber, String payload) {
        execute(CorebankEnvironment.AUDIT_DATABASE, connection -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET session_replication_role = replica");
            }
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE audit_record SET payload = ? WHERE sequence_number = ?")) {
                update.setString(1, payload);
                update.setLong(2, sequenceNumber);
                if (update.executeUpdate() != 1) {
                    throw new IllegalStateException("No audit record " + sequenceNumber);
                }
            }
        });
    }

    private List<Map<String, Object>> query(String database, String sql, String parameter) {
        List<Map<String, Object>> rows = new ArrayList<>();
        execute(database, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, parameter);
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
