package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.RuleVersionStore;
import io.github.egeozdemirr.corebank.aml.domain.rule.ParameterDigest;
import io.github.egeozdemirr.corebank.aml.domain.rule.RegisteredRuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleWeight;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The rule_version table; the database refuses to change or remove a row (V1__rule_versions.sql). */
@Repository
class JdbcRuleVersionStore implements RuleVersionStore {

    private final JdbcClient jdbc;

    JdbcRuleVersionStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void addIfAbsent(RegisteredRuleVersion version) {
        // Instances starting together may add the same version; the first one wins and the others compare with it.
        jdbc.sql("""
                        INSERT INTO rule_version (rule_id, version, weight, parameters, parameter_digest, registered_at)
                        VALUES (:ruleId, :version, :weight, :parameters, :digest, :registeredAt)
                        ON CONFLICT (rule_id, version) DO NOTHING""")
                .param("ruleId", version.reference().ruleId().value())
                .param("version", version.reference().version().number())
                .param("weight", version.weight().value())
                .param("parameters", version.parameters())
                .param("digest", version.digest().hex())
                .param("registeredAt", Timestamp.from(version.registeredAt()))
                .update();
    }

    @Override
    public Optional<RegisteredRuleVersion> find(RuleReference reference) {
        return jdbc.sql("""
                        SELECT rule_id, version, weight, parameters, parameter_digest, registered_at
                        FROM rule_version WHERE rule_id = :ruleId AND version = :version""")
                .param("ruleId", reference.ruleId().value())
                .param("version", reference.version().number())
                .query((row, rowNumber) -> registeredVersion(row))
                .optional();
    }

    private static RegisteredRuleVersion registeredVersion(ResultSet row) throws SQLException {
        RuleReference reference = new RuleReference(new RuleId(row.getString("rule_id")),
                new RuleVersion(row.getInt("version")));
        return new RegisteredRuleVersion(reference, new RuleWeight(row.getBigDecimal("weight")),
                row.getString("parameters"), new ParameterDigest(row.getString("parameter_digest")),
                row.getTimestamp("registered_at").toInstant());
    }
}
