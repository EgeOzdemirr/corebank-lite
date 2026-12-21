package io.github.egeozdemirr.corebank.aml.infrastructure.risk;

import io.github.egeozdemirr.corebank.aml.application.RiskScoreModelService;
import io.github.egeozdemirr.corebank.aml.domain.risk.RiskScoreModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The risk score model in force (ADR-0028, K20), registered while the context starts: a version configured with
 * another half-life than it was registered with stops the start before any score is calculated.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RiskScoreProperties.class)
class RiskScoreConfig {

    private static final Logger LOG = LoggerFactory.getLogger(RiskScoreConfig.class);

    @Bean
    RiskScoreModel riskScoreModel(RiskScoreProperties properties, RiskScoreModelService models) {
        RiskScoreModel model = models.register(properties.model().toModel());
        LOG.info("Risk score model in force: v{}, half-life {}", model.version(), model.halfLife());
        return model;
    }
}
