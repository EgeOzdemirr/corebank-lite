package io.github.egeozdemirr.corebank.aml.infrastructure.rule;

import io.github.egeozdemirr.corebank.aml.application.RuleVersionService;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ResourceLoader;

/**
 * The rule versions in force (ADR-0028), registered while the context starts: a version that differs from rules.lock
 * or from its registered parameters stops the start before any event is read.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RulesProperties.class)
class RulesConfig {

    private static final Logger LOG = LoggerFactory.getLogger(RulesConfig.class);

    @Bean
    RuleSet rulesInForce(RulesProperties properties, ResourceLoader resources, RuleVersionService ruleVersions) {
        RuleSet rules = ruleVersions.register(properties.toRuleSet(),
                RulesLockFile.read(resources.getResource(RulesLockFile.LOCATION)));
        LOG.info("Rule versions in force: {}", rules.references());
        return rules;
    }
}
