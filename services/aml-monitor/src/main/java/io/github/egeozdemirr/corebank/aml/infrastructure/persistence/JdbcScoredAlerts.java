package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.ScoredAlerts;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerAlert;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.risk.ScoredAlert;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleWeight;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Alerts joined with their accounts' customers and their rule versions' weights. */
@Repository
class JdbcScoredAlerts implements ScoredAlerts {

    private final JdbcClient jdbc;

    JdbcScoredAlerts(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<CustomerId> customersWithAlerts() {
        return jdbc.sql("""
                        SELECT DISTINCT account.customer_id
                        FROM aml_alert alert JOIN aml_account account ON account.account_id = alert.account_id
                        ORDER BY account.customer_id""")
                .query((row, rowNumber) -> new CustomerId(row.getObject("customer_id", UUID.class)))
                .list();
    }

    @Override
    public List<CustomerAlert> alertsOf(CustomerId customer) {
        return jdbc.sql("""
                        SELECT alert.alert_id, alert.rule_id, alert.rule_version, version.weight, alert.detected_at,
                            alert.account_id, list.source, matched.list_entry_id
                        FROM aml_alert alert
                        JOIN aml_account account ON account.account_id = alert.account_id
                        JOIN rule_version version
                            ON version.rule_id = alert.rule_id AND version.version = alert.rule_version
                        LEFT JOIN aml_alert_sanctions_match matched ON matched.alert_id = alert.alert_id
                        LEFT JOIN sanctions_list_version list ON list.version_id = matched.list_version_id
                        WHERE account.customer_id = :customerId
                        ORDER BY alert.detected_at, alert.alert_id""")
                .param("customerId", customer.value())
                .query((row, rowNumber) -> new CustomerAlert(scoredAlert(row), sanctionsMatch(row)))
                .list();
    }

    @Override
    public long countWithoutCustomer() {
        return jdbc.sql("""
                        SELECT count(*) FROM aml_alert alert
                        WHERE NOT EXISTS (
                            SELECT 1 FROM aml_account account WHERE account.account_id = alert.account_id)""")
                .query(Long.class).single();
    }

    /** The match's grouping key, whose list entry stays the same from one list version to the next. */
    private static Optional<MatchGroupingKey> sanctionsMatch(ResultSet row) throws SQLException {
        String listedEntry = row.getString("list_entry_id");
        if (listedEntry == null) {
            return Optional.empty();
        }
        return Optional.of(new MatchGroupingKey(new AccountId(row.getObject("account_id", UUID.class)),
                SanctionsSource.valueOf(row.getString("source")), new ListEntryId(listedEntry)));
    }

    /** The columns alert_id, rule_id, rule_version, weight and detected_at of a row, as one scored alert. */
    static ScoredAlert scoredAlert(ResultSet row) throws SQLException {
        return new ScoredAlert(new AlertId(row.getObject("alert_id", UUID.class)),
                new RuleReference(new RuleId(row.getString("rule_id")), new RuleVersion(row.getInt("rule_version"))),
                new RuleWeight(row.getBigDecimal("weight")), row.getTimestamp("detected_at").toInstant());
    }
}
