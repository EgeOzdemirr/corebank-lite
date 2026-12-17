package io.github.egeozdemirr.corebank.aml.infrastructure.rule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.RulesLock;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.DefaultResourceLoader;

/**
 * Fails the build when aml-rules.yml and rules.lock disagree: a locked version's parameters changed, or a new version
 * has no line yet (ADR-0028). The failure names the line a new version needs.
 */
class RulesLockTest {

    private static final String PREFIX = "corebank.aml.rules";

    @Test
    void everyRuleVersionInForceMatchesRulesLock() throws IOException {
        RulesLock lock = RulesLockFile.read(new DefaultResourceLoader().getResource(RulesLockFile.LOCATION));

        RuleSet rules = rulesInForce();

        assertThat(rules.definitions()).isNotEmpty();
        rules.definitions().forEach(lock::check);
    }

    @Test
    void everyRuleHasAVersionInForce() throws IOException {
        assertThat(rulesInForce().definitions()).map(RuleDefinition::ruleId).containsExactly(
                new RuleId("R01"), new RuleId("R02"), new RuleId("R03"), new RuleId("R04"));
    }

    @Test
    void aMissingParameterStopsTheStart() {
        Binder binder = new Binder(List.of(new MapConfigurationPropertySource(Map.of(
                PREFIX + ".currency", "TRY",
                PREFIX + ".new-account.version", "1",
                PREFIX + ".new-account.weight", "1.00",
                PREFIX + ".new-account.period-after-opening", "7d"))),
                null, ApplicationConversionService.getSharedInstance());

        assertThatThrownBy(() -> binder.bind(PREFIX, RulesProperties.class)).isInstanceOf(BindException.class);
    }

    private static RuleSet rulesInForce() throws IOException {
        var sources = new YamlPropertySourceLoader().load("aml-rules", new ClassPathResource("aml-rules.yml"));
        Binder binder = new Binder(ConfigurationPropertySources.from(sources), null,
                ApplicationConversionService.getSharedInstance());
        return binder.bind(PREFIX, RulesProperties.class).get().toRuleSet();
    }
}
