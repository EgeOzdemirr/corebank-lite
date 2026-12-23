package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.DecidedRecords;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.DecidedRecord;
import io.github.egeozdemirr.corebank.aml.domain.casework.RecordDeletion;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Deletes cases and dismissed alerts with every row that belongs to them (V14). The database deletes nothing that is
 * not named in aml_record_deletion first, and takes a name there only once its record is due.
 */
@Repository
class JdbcDecidedRecords implements DecidedRecords {

    /**
     * The record waits for the retention job, which erases the parties of its transfers first and counts them. Parties
     * kept for an alert that is not due itself are that alert's, and stay.
     */
    private static final String NO_PARTIES_TO_ERASE = """
            AND NOT EXISTS (
                SELECT 1
                  FROM aml_alert_transfer named
                  JOIN aml_alert_party party ON party.transfer_id = named.transfer_id AND party.state = 'KEPT'
                 WHERE named.alert_id IN ({alerts})
                   AND NOT EXISTS (
                       SELECT 1
                         FROM aml_alert_transfer shared
                         JOIN aml_alert_decision latest ON latest.alert_id = shared.alert_id
                        WHERE shared.transfer_id = named.transfer_id
                          AND (latest.outcome IS NULL OR latest.decided_at > :decidedBefore)))
            """;
    private static final String DUE_CASES = """
            SELECT closed.case_id AS id, closed.account_id, closed.closed_at AS decided_at
              FROM aml_case closed
             WHERE closed.status = 'CLOSED' AND closed.closed_at <= :decidedBefore
               AND NOT EXISTS (SELECT 1 FROM aml_evidence_key kept WHERE kept.case_id = closed.case_id)
               AND NOT EXISTS (SELECT 1 FROM aml_evidence_notes_key kept WHERE kept.case_id = closed.case_id)
            """ + noPartiesToErase(
            "SELECT joined.alert_id FROM aml_case_alert joined WHERE joined.case_id = closed.case_id") + """
             ORDER BY closed.closed_at LIMIT :limit FOR UPDATE OF closed SKIP LOCKED""";
    private static final String DUE_DISMISSALS = """
            SELECT dismissal.alert_id AS id, alert.account_id, decision.decided_at
              FROM aml_alert_dismissal dismissal
              JOIN aml_alert alert ON alert.alert_id = dismissal.alert_id
              JOIN aml_alert_decision decision ON decision.alert_id = dismissal.alert_id
             WHERE decision.outcome IS NOT NULL AND decision.decided_at <= :decidedBefore
               AND NOT EXISTS (SELECT 1 FROM aml_case_alert joined WHERE joined.alert_id = dismissal.alert_id)
            """ + noPartiesToErase("dismissal.alert_id") + """
             ORDER BY decision.decided_at LIMIT :limit FOR UPDATE OF dismissal SKIP LOCKED""";
    private static final String ALERTS_OF_CASES = "SELECT alert_id FROM aml_case_alert WHERE case_id IN (:ids)";
    private static final String TRANSFERS_OF_ALERTS =
            "SELECT DISTINCT transfer_id FROM aml_alert_transfer WHERE alert_id IN (:ids)";
    private static final String NAME_CASES = """
            INSERT INTO aml_record_deletion (kind, record_id, decided_at, deleted_at)
            SELECT 'CASE', case_id, closed_at, :now FROM aml_case WHERE case_id IN (:ids)""";
    private static final String NAME_ALERTS = """
            INSERT INTO aml_record_deletion (kind, record_id, decided_at, deleted_at)
            SELECT 'ALERT', alert_id, decided_at, :now FROM aml_alert_decision WHERE alert_id IN (:ids)""";
    /** The job aml-risk-score calculates such a customer's score again within the hour, without the deleted alerts. */
    private static final String DELETE_SCORES = """
            DELETE FROM customer_risk_score
             WHERE customer_id IN (SELECT customer_id FROM customer_risk_contribution WHERE alert_id IN (:ids))""";
    /** In the order of their foreign keys. */
    private static final List<String> DELETE_ALERTS = List.of(
            DELETE_SCORES,
            "DELETE FROM aml_case_alert WHERE alert_id IN (:ids)",
            "DELETE FROM aml_alert_dismissal WHERE alert_id IN (:ids)",
            "DELETE FROM aml_alert_sanctions_match WHERE alert_id IN (:ids)",
            "DELETE FROM aml_alert_trigger WHERE alert_id IN (:ids)",
            "DELETE FROM aml_alert_transfer WHERE alert_id IN (:ids)",
            "DELETE FROM aml_alert WHERE alert_id IN (:ids)");
    private static final String DELETE_PARTIES = """
            DELETE FROM aml_alert_party party
             WHERE party.transfer_id IN (:ids)
               AND NOT EXISTS (SELECT 1 FROM aml_alert_transfer named WHERE named.transfer_id = party.transfer_id)""";
    private static final List<String> DELETE_CASES = List.of(
            "DELETE FROM aml_evidence_pack WHERE case_id IN (:ids)",
            "DELETE FROM aml_case_step WHERE case_id IN (:ids)",
            "DELETE FROM aml_case WHERE case_id IN (:ids)");
    private static final String ALERTS = "{alerts}";
    private static final String IDS = "ids";
    private static final String NOW = "now";

    private final JdbcClient jdbc;

    JdbcDecidedRecords(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<RecordDeletion> deleteCases(Instant closedBefore, Instant now, int limit) {
        List<Due> due = due(DUE_CASES, closedBefore, limit);
        if (due.isEmpty()) {
            return List.of();
        }
        Set<UUID> cases = Due.ids(due);
        List<UUID> alerts = jdbc.sql(ALERTS_OF_CASES).param(IDS, cases).query(UUID.class).list();
        name(NAME_CASES, cases, now);
        deleteAlerts(alerts, now);
        DELETE_CASES.forEach(statement -> jdbc.sql(statement).param(IDS, cases).update());
        return deletions(due, id -> new DecidedRecord.ClosedCase(new CaseId(id)), now);
    }

    @Override
    public List<RecordDeletion> deleteDismissals(Instant decidedBefore, Instant now, int limit) {
        List<Due> due = due(DUE_DISMISSALS, decidedBefore, limit);
        if (due.isEmpty()) {
            return List.of();
        }
        deleteAlerts(Due.ids(due), now);
        return deletions(due, id -> new DecidedRecord.DismissedAlert(new AlertId(id)), now);
    }

    private static String noPartiesToErase(String alertsOfTheRecord) {
        return NO_PARTIES_TO_ERASE.replace(ALERTS, alertsOfTheRecord);
    }

    private List<Due> due(String query, Instant decidedBefore, int limit) {
        return jdbc.sql(query).param("decidedBefore", Timestamp.from(decidedBefore)).param("limit", limit)
                .query((row, number) -> Due.read(row)).list();
    }

    private void deleteAlerts(Iterable<UUID> alerts, Instant now) {
        List<UUID> transfers = jdbc.sql(TRANSFERS_OF_ALERTS).param(IDS, alerts).query(UUID.class).list();
        name(NAME_ALERTS, alerts, now);
        DELETE_ALERTS.forEach(statement -> jdbc.sql(statement).param(IDS, alerts).update());
        if (!transfers.isEmpty()) {
            jdbc.sql(DELETE_PARTIES).param(IDS, transfers).update();
        }
    }

    private void name(String statement, Iterable<UUID> records, Instant now) {
        jdbc.sql(statement).param(IDS, records).param(NOW, Timestamp.from(now)).update();
    }

    private static List<RecordDeletion> deletions(List<Due> due, Function<UUID, DecidedRecord> record, Instant now) {
        return due.stream().map(ended -> new RecordDeletion(record.apply(ended.id()), ended.account(),
                ended.decidedAt(), now)).toList();
    }

    /** A record whose time has come. */
    private record Due(UUID id, AccountId account, Instant decidedAt) {

        static Due read(ResultSet row) throws SQLException {
            return new Due(row.getObject("id", UUID.class), new AccountId(row.getObject("account_id", UUID.class)),
                    Rows.instant(row, "decided_at"));
        }

        static Set<UUID> ids(List<Due> due) {
            return due.stream().map(Due::id).collect(Collectors.toUnmodifiableSet());
        }
    }
}
