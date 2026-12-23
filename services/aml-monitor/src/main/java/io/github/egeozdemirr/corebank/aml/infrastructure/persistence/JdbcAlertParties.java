package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.AlertParties;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.PartyRetention;
import io.github.egeozdemirr.corebank.aml.domain.party.TransferParties;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The parties of alerted transfers (V3__personal_data.sql), encrypted with {@link PartyEncryption}. The database
 * allows only the changes this class makes: unavailable parties arriving, and kept parties erased once due.
 */
@Repository
class JdbcAlertParties implements AlertParties {

    private static final String KEEP = """
            INSERT INTO aml_alert_party (transfer_id, state, source_iban_hash, target_iban_hash, source_iban,
                                         target_iban, beneficiary_name, recorded_at)
            VALUES (:transferId, 'KEPT', :sourceIbanHash, :targetIbanHash, :sourceIban, :targetIban, :beneficiaryName,
                    :recordedAt)
            ON CONFLICT (transfer_id) DO UPDATE
               SET state = 'KEPT', source_iban_hash = excluded.source_iban_hash,
                   target_iban_hash = excluded.target_iban_hash, source_iban = excluded.source_iban,
                   target_iban = excluded.target_iban, beneficiary_name = excluded.beneficiary_name
             WHERE aml_alert_party.state = 'UNAVAILABLE'""";
    private static final String ALERTED_WITHOUT_PARTIES = """
            SELECT DISTINCT alerted.transfer_id
              FROM aml_alert_transfer alerted
              JOIN aml_alert alert ON alert.alert_id = alerted.alert_id
             WHERE alert.recorded_at < :recordedBefore
               AND NOT EXISTS (SELECT 1 FROM aml_alert_party party WHERE party.transfer_id = alerted.transfer_id)
               AND NOT EXISTS (SELECT 1 FROM held_transfer_party held WHERE held.transfer_id = alerted.transfer_id)
             LIMIT :limit""";
    private static final String MARK_UNAVAILABLE = """
            INSERT INTO aml_alert_party (transfer_id, state, recorded_at) VALUES (:transferId, 'UNAVAILABLE', :markedAt)
            ON CONFLICT (transfer_id) DO NOTHING""";
    private static final String ERASE_DUE = """
            UPDATE aml_alert_party
               SET state = 'ERASED', source_iban_hash = NULL, target_iban_hash = NULL, source_iban = NULL,
                   target_iban = NULL, beneficiary_name = NULL, erased_at = :now
             WHERE transfer_id IN (
                   SELECT due.transfer_id FROM aml_alert_party due
                    WHERE due.state = 'KEPT' AND due.erase_after <= :now
                      AND NOT EXISTS (SELECT 1 FROM aml_alert_transfer alerted
                                        JOIN aml_alert_decision decision ON decision.alert_id = alerted.alert_id
                                       WHERE alerted.transfer_id = due.transfer_id AND decision.outcome IS NULL)
                    ORDER BY due.erase_after LIMIT :limit FOR UPDATE OF due SKIP LOCKED)""";
    private static final String SCHEDULE = """
            WITH retention (outcome, seconds) AS (
                VALUES ('FALSE_POSITIVE', :falsePositive), ('TRUE_POSITIVE_NO_REPORT', :noReport),
                       ('STR_DRAFTED', :reported)),
            decided AS (
                SELECT kept.transfer_id,
                       max(decision.decided_at + make_interval(secs => retention.seconds)) AS erase_after
                  FROM aml_alert_party kept
                  JOIN aml_alert_transfer alerted ON alerted.transfer_id = kept.transfer_id
                  JOIN aml_alert_decision decision ON decision.alert_id = alerted.alert_id
                  LEFT JOIN retention ON retention.outcome = decision.outcome
                 WHERE kept.state = 'KEPT'
                 GROUP BY kept.transfer_id
                HAVING bool_and(decision.outcome IS NOT NULL))
            UPDATE aml_alert_party party
               SET erase_after = decided.erase_after
              FROM decided
             WHERE party.transfer_id = decided.transfer_id
               AND (party.erase_after IS NULL OR party.erase_after < decided.erase_after)""";

    private final JdbcClient jdbc;
    private final PartyEncryption encryption;

    JdbcAlertParties(JdbcClient jdbc, PartyEncryption encryption) {
        this.jdbc = jdbc;
        this.encryption = encryption;
    }

    @Override
    public void keep(TransferParties parties, Instant keptAt) {
        encryption.bind(jdbc.sql(KEEP), parties, PartyEncryption.ALERT)
                .param("transferId", parties.transferId().value())
                .param("recordedAt", Timestamp.from(keptAt))
                .update();
    }

    @Override
    public List<TransferId> alertedWithoutParties(Instant alertsRecordedBefore, int limit) {
        return jdbc.sql(ALERTED_WITHOUT_PARTIES)
                .param("recordedBefore", Timestamp.from(alertsRecordedBefore))
                .param("limit", limit)
                .query(UUID.class).list().stream().map(TransferId::new).toList();
    }

    @Override
    public void markUnavailable(TransferId transfer, Instant markedAt) {
        jdbc.sql(MARK_UNAVAILABLE)
                .param("transferId", transfer.value())
                .param("markedAt", Timestamp.from(markedAt))
                .update();
    }

    @Override
    public int scheduleErasure(PartyRetention retention) {
        return jdbc.sql(SCHEDULE)
                .param("falsePositive", retention.after(ClosureOutcome.FALSE_POSITIVE).toSeconds())
                .param("noReport", retention.after(ClosureOutcome.TRUE_POSITIVE_NO_REPORT).toSeconds())
                .param("reported", retention.after(ClosureOutcome.STR_DRAFTED).toSeconds())
                .update();
    }

    @Override
    public int eraseDue(Instant now, int limit) {
        return jdbc.sql(ERASE_DUE).param("now", Timestamp.from(now)).param("limit", limit).update();
    }
}
