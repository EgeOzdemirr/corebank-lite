package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.PartyNames;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads names from the kept and the held parties (V3) and the account holders (V8), and no IBAN. The hold counts too: a
 * note may be written before the job has kept the parties of a new alert.
 */
@Repository
class JdbcPartyNames implements PartyNames {

    private static final String PLACE = "{alerts}";
    private static final String ONE_ALERT = "(:subject)";
    private static final String ALERTS_IN_CASE = "(SELECT alert_id FROM aml_case_alert WHERE case_id = :subject)";
    private static final String BENEFICIARIES = """
            SELECT DISTINCT alerted.transfer_id AS bound_to, party.beneficiary_name AS kept,
                   held.beneficiary_name AS held
              FROM aml_alert_transfer alerted
              LEFT JOIN aml_alert_party party ON party.transfer_id = alerted.transfer_id
              LEFT JOIN held_transfer_party held ON held.transfer_id = alerted.transfer_id
             WHERE coalesce(party.beneficiary_name, held.beneficiary_name) IS NOT NULL
               AND alerted.alert_id IN {alerts}""";
    private static final String HOLDERS = """
            SELECT account_id AS bound_to, holder_name FROM screened_party
             WHERE account_id IN (SELECT account_id FROM aml_alert WHERE alert_id IN {alerts})""";

    private final JdbcClient jdbc;
    private final FieldCipher cipher;

    JdbcPartyNames(JdbcClient jdbc, FieldCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    @Override
    public Set<PartyName> ofPartiesOf(AlertId alert) {
        return names(ONE_ALERT, alert.value());
    }

    @Override
    public Set<PartyName> ofPartiesOf(CaseId examined) {
        return names(ALERTS_IN_CASE, examined.value());
    }

    private Set<PartyName> names(String alerts, UUID subject) {
        Stream<PartyName> beneficiaries = jdbc.sql(BENEFICIARIES.replace(PLACE, alerts)).param("subject", subject)
                .query((row, number) -> beneficiary(row)).list().stream();
        Stream<PartyName> holders = jdbc.sql(HOLDERS.replace(PLACE, alerts)).param("subject", subject)
                .query((row, number) -> name(row, "holder_name", ProtectedColumn.SCREENED_HOLDER_NAME)).list().stream();
        return Stream.concat(beneficiaries, holders).collect(Collectors.toUnmodifiableSet());
    }

    private PartyName beneficiary(ResultSet row) throws SQLException {
        return row.getBytes("kept") == null ? name(row, "held", ProtectedColumn.HELD_BENEFICIARY_NAME)
                : name(row, "kept", ProtectedColumn.ALERT_BENEFICIARY_NAME);
    }

    private PartyName name(ResultSet row, String column, ProtectedColumn origin) throws SQLException {
        return new PartyName(cipher.decrypt(row.getBytes(column), origin, row.getObject("bound_to", UUID.class)));
    }
}
