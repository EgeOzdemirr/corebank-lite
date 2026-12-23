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
    public Optional<AlertedParties> inCase(CaseId caseId, TransferId transfer) {
        return jdbc.sql(IN_CASE).param("caseId", caseId.value()).param("transferId", transfer.value())
                .query((row, number) -> read(row)).optional();
    }

    private AlertedParties read(ResultSet row) throws SQLException {
        TransferId transfer = new TransferId(row.getObject("transfer_id", UUID.class));
        String stored = row.getString("state");
        AlertPartyState state = stored == null ? AlertPartyState.PENDING : AlertPartyState.valueOf(stored);
        if (state == AlertPartyState.KEPT) {
            return AlertedParties.kept(transfer, encryption.readDetails(row, transfer, PartyEncryption.ALERT));
        }
        return AlertedParties.without(transfer, state);
    }
}
