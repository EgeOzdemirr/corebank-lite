package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.AlertedPartyReader;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertPartyState;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertedParties;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads alerted transfers with their parties (V3); a transfer without a row waits for the hold job. */
@Repository
class JdbcAlertedPartyReader implements AlertedPartyReader {

    private static final String SELECT = """
            SELECT alerted.transfer_id, party.state, party.source_iban, party.target_iban, party.beneficiary_name
              FROM aml_alert_transfer alerted
              LEFT JOIN aml_alert_party party ON party.transfer_id = alerted.transfer_id
            """;
    private static final String OF_ALERT = SELECT + " WHERE alerted.alert_id = :alertId ORDER BY alerted.position";
    private static final String IN_CASE = SELECT + """
              JOIN aml_case_alert joined ON joined.alert_id = alerted.alert_id
             WHERE joined.case_id = :caseId AND alerted.transfer_id = :transferId
             LIMIT 1""";

    private static final String HELD = "HELD";
    private static final String EXAMINED = """
            SELECT examined.transfer_id,
                   CASE WHEN held.transfer_id IS NULL OR party.state IN ('KEPT', 'ERASED') THEN party.state
                        ELSE 'HELD' END AS state,
                   coalesce(party.source_iban, held.source_iban) AS source_iban,
                   coalesce(party.target_iban, held.target_iban) AS target_iban,
                   coalesce(party.beneficiary_name, held.beneficiary_name) AS beneficiary_name
              FROM (SELECT DISTINCT alerted.transfer_id
                      FROM aml_case_alert joined
                      JOIN aml_alert_transfer alerted ON alerted.alert_id = joined.alert_id
                     WHERE joined.case_id = :caseId) examined
              LEFT JOIN aml_alert_party party ON party.transfer_id = examined.transfer_id
              LEFT JOIN held_transfer_party held ON held.transfer_id = examined.transfer_id
             ORDER BY examined.transfer_id""";
    private static final String CASE_ID = "caseId";

    private final JdbcClient jdbc;
    private final PartyEncryption encryption;

    JdbcAlertedPartyReader(JdbcClient jdbc, PartyEncryption encryption) {
        this.jdbc = jdbc;
        this.encryption = encryption;
    }

    @Override
    public List<AlertedParties> ofAlert(AlertId alert) {
        return jdbc.sql(OF_ALERT).param("alertId", alert.value()).query((row, number) -> read(row)).list();
    }

    @Override
    public List<AlertedParties> partiesExaminedIn(CaseId caseId) {
        return jdbc.sql(EXAMINED).param(CASE_ID, caseId.value()).query((row, number) -> read(row)).list();
    }

    @Override
    public Optional<AlertedParties> inCase(CaseId caseId, TransferId transfer) {
        return jdbc.sql(IN_CASE).param(CASE_ID, caseId.value()).param("transferId", transfer.value())
                .query((row, number) -> read(row)).optional();
    }

    private AlertedParties read(ResultSet row) throws SQLException {
        TransferId transfer = new TransferId(row.getObject("transfer_id", UUID.class));
        String stored = row.getString("state");
        if (HELD.equals(stored)) {
            return AlertedParties.kept(transfer, encryption.readDetails(row, transfer, PartyEncryption.HELD));
        }
        AlertPartyState state = stored == null ? AlertPartyState.PENDING : AlertPartyState.valueOf(stored);
        if (state == AlertPartyState.KEPT) {
            return AlertedParties.kept(transfer, encryption.readDetails(row, transfer, PartyEncryption.ALERT));
        }
        return AlertedParties.without(transfer, state);
    }
}
