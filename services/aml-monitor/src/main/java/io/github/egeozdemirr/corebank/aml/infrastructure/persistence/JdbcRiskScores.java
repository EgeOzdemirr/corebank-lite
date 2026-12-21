package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.RiskScoreReader;
import io.github.egeozdemirr.corebank.aml.application.RiskScores;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskContribution;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScore;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The customer_risk_score table and its breakdown (V5__risk_scores.sql), replaced as a whole per customer and read
 * back in the order it was stored, the largest contribution first.
 */
@Repository
class JdbcRiskScores implements RiskScores, RiskScoreReader {

    private static final String CUSTOMER_ID = "customerId";

    private final JdbcClient jdbc;

    JdbcRiskScores(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void replace(RiskScore score) {
        jdbc.sql("DELETE FROM customer_risk_score WHERE customer_id = :customerId")
                .param(CUSTOMER_ID, score.customer().value())
                .update();
        jdbc.sql("""
                        INSERT INTO customer_risk_score (customer_id, model_version, score, alerts, calculated_at)
                        VALUES (:customerId, :modelVersion, :score, :alerts, :calculatedAt)""")
                .param(CUSTOMER_ID, score.customer().value())
                .param("modelVersion", score.modelVersion())
                .param("score", score.score())
                .param("alerts", score.contributions().size())
                .param("calculatedAt", Timestamp.from(score.calculatedAt()))
                .update();
        List<RiskContribution> contributions = score.contributions();
        for (int position = 0; position < contributions.size(); position++) {
            insert(score, position, contributions.get(position));
        }
    }

    private void insert(RiskScore score, int position, RiskContribution contribution) {
        jdbc.sql("""
                        INSERT INTO customer_risk_contribution (customer_id, alert_id, position, rule_id,
                            rule_version, weight, detected_at, decay, contribution)
                        VALUES (:customerId, :alertId, :position, :ruleId, :ruleVersion, :weight, :detectedAt,
                            :decay, :contribution)""")
                .param(CUSTOMER_ID, score.customer().value())
                .param("alertId", contribution.alert().alertId().value())
                .param("position", position)
                .param("ruleId", contribution.alert().rule().ruleId().value())
                .param("ruleVersion", contribution.alert().rule().version().number())
                .param("weight", contribution.alert().weight().value())
                .param("detectedAt", Timestamp.from(contribution.alert().detectedAt()))
                .param("decay", contribution.decay())
                .param("contribution", contribution.contribution())
                .update();
    }

    @Override
    public Optional<RiskScore> find(CustomerId customer) {
        List<RiskContribution> contributions = jdbc.sql("""
                        SELECT alert_id, rule_id, rule_version, weight, detected_at, decay, contribution
                        FROM customer_risk_contribution WHERE customer_id = :customerId ORDER BY position""")
                .param(CUSTOMER_ID, customer.value())
                .query((row, rowNumber) -> contribution(row))
                .list();
        return jdbc.sql("""
                        SELECT model_version, score, calculated_at FROM customer_risk_score
                        WHERE customer_id = :customerId""")
                .param(CUSTOMER_ID, customer.value())
                .query((row, rowNumber) -> new RiskScore(customer, row.getInt("model_version"),
                        row.getTimestamp("calculated_at").toInstant(), row.getBigDecimal("score"), contributions))
                .optional();
    }

    private static RiskContribution contribution(ResultSet row) throws SQLException {
        return new RiskContribution(JdbcScoredAlerts.scoredAlert(row), row.getBigDecimal("decay"),
                row.getBigDecimal("contribution"));
    }
}
