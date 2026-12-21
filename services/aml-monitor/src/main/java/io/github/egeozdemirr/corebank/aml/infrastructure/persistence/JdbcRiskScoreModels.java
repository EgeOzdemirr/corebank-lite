package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.RiskScoreModels;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScoreModel;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The risk_score_model table; the database refuses to change or remove a row (V5__risk_scores.sql). The half-life is
 * an interval there and whole seconds here.
 */
@Repository
class JdbcRiskScoreModels implements RiskScoreModels {

    private final JdbcClient jdbc;

    JdbcRiskScoreModels(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void addIfAbsent(RiskScoreModel model, Instant registeredAt) {
        // Instances starting together may add the same version; the first one wins and the others compare with it.
        jdbc.sql("""
                        INSERT INTO risk_score_model (version, half_life, registered_at)
                        VALUES (:version, make_interval(secs => :halfLifeSeconds), :registeredAt)
                        ON CONFLICT (version) DO NOTHING""")
                .param("version", model.version())
                .param("halfLifeSeconds", model.halfLife().toSeconds())
                .param("registeredAt", Timestamp.from(registeredAt))
                .update();
    }

    @Override
    public Optional<RiskScoreModel> find(int version) {
        return jdbc.sql("""
                        SELECT version, CAST(EXTRACT(EPOCH FROM half_life) AS BIGINT) AS half_life_seconds
                        FROM risk_score_model WHERE version = :version""")
                .param("version", version)
                .query((row, rowNumber) -> new RiskScoreModel(row.getInt("version"),
                        Duration.ofSeconds(row.getLong("half_life_seconds"))))
                .optional();
    }
}
