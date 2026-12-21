package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.ScoredAlerts;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.risk.ScoredAlert;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleWeight;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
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
    public List<ScoredAlert> alertsOf(CustomerId customer) {
        return jdbc.sql("""
                        SELECT alert.alert_id, alert.rule_id, alert.rule_version, version.weight, alert.detected_at
                        FROM aml_alert alert
                        JOIN aml_account account ON account.account_id = alert.account_id
                        JOIN rule_version version
                            ON version.rule_id = alert.rule_id AND version.version = alert.rule_version
                        WHERE account.customer_id = :customerId
                        ORDER BY alert.detected_at, alert.alert_id""")
                .param("customerId", customer.value())
                .query((row, rowNumber) -> scoredAlert(row))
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

    /** The columns alert_id, rule_id, rule_version, weight and detected_at of a row, as one scored alert. */
    static ScoredAlert scoredAlert(ResultSet row) throws SQLException {
        return new ScoredAlert(new AlertId(row.getObject("alert_id", UUID.class)),
                new RuleReference(new RuleId(row.getString("rule_id")), new RuleVersion(row.getInt("rule_version"))),
                new RuleWeight(row.getBigDecimal("weight")), row.getTimestamp("detected_at").toInstant());
    }
}
