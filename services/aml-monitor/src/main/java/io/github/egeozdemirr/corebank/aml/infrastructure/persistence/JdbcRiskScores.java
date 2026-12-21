package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.RiskScores;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskContribution;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScore;
import java.sql.Timestamp;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The customer_risk_score table and its breakdown (V5__risk_scores.sql), replaced as a whole per customer. */
@Repository
class JdbcRiskScores implements RiskScores {

    private final JdbcClient jdbc;

    JdbcRiskScores(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void replace(RiskScore score) {
        jdbc.sql("DELETE FROM customer_risk_score WHERE customer_id = :customerId")
                .param("customerId", score.customer().value())
                .update();
        jdbc.sql("""
                        INSERT INTO customer_risk_score (customer_id, model_version, score, alerts, calculated_at)
                        VALUES (:customerId, :modelVersion, :score, :alerts, :calculatedAt)""")
                .param("customerId", score.customer().value())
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
                .param("customerId", score.customer().value())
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
}
