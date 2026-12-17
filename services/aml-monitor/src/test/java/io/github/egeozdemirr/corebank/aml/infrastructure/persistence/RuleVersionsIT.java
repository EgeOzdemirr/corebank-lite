package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import static io.github.egeozdemirr.corebank.aml.support.TestRules.lockOf;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.ruleSet;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.application.RuleVersionService;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersionConflictException;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleWeight;
import io.github.egeozdemirr.corebank.aml.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.PostgresContainerConfiguration;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The start registers the rule versions in force; the table keeps them for good (ADR-0028). */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class RuleVersionsIT {

    @Autowired
    private RuleSet rulesInForce;

    @Autowired
    private RuleVersionService ruleVersions;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void theStartRegisteredEveryVersionInForceWithItsDigest() {
        for (RuleDefinition definition : rulesInForce.definitions()) {
            String digest = jdbc.sql("SELECT parameter_digest FROM rule_version WHERE rule_id = ? AND version = ?")
                    .params(definition.ruleId().value(), definition.version().number())
                    .query(String.class).single();
            assertThat(digest).isEqualTo(definition.digest().hex());
        }
    }

    @Test
    void registeringTheSameVersionsAgainChangesNothing() {
        long before = rows();

        ruleVersions.register(rulesInForce, lockOf(rulesInForce.definitions().toArray(RuleDefinition[]::new)));

        assertThat(rows()).isEqualTo(before);
    }

    @Test
    void aRegisteredVersionWithOtherParametersIsRefused() {
        RuleDefinition registered = rulesInForce.definitions().getFirst();
        RuleDefinition changed = new RuleDefinition(registered.version(),
                new RuleWeight(registered.weight().value().add(BigDecimal.ONE)), registered.parameters());

        assertThatThrownBy(() -> ruleVersions.register(ruleSet(changed), lockOf(changed)))
                .isInstanceOf(RuleVersionConflictException.class);
    }

    @Test
    void theDatabaseRefusesToChangeOrRemoveARuleVersion() {
        assertThatThrownBy(() -> jdbc.sql("UPDATE rule_version SET weight = weight + 1").update())
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM rule_version").update())
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.sql("TRUNCATE rule_version").update())
                .isInstanceOf(DataAccessException.class);
        assertThat(rows()).isEqualTo(rulesInForce.definitions().size());
    }

    private long rows() {
        return jdbc.sql("SELECT count(*) FROM rule_version").query(Long.class).single();
    }
}
