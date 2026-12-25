package io.github.egeozdemirr.corebank.itgc.infrastructure.acceptance;

import io.github.egeozdemirr.corebank.itgc.domain.acceptance.RiskAcceptances;
import io.github.egeozdemirr.corebank.itgc.domain.change.ChangeCompensations;
import io.github.egeozdemirr.corebank.itgc.domain.change.ChangePolicy;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Reads the accepted risks of risk-acceptances.yml; an incomplete one stops the start. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RiskAcceptanceProperties.class)
class RiskAcceptanceConfig {

    @Bean
    RiskAcceptances riskAcceptances(RiskAcceptanceProperties properties) {
        return properties.toRegister();
    }

    @Bean
    ChangeCompensations changeCompensations(ChangePolicy policy, RiskAcceptanceProperties properties) {
        return new ChangeCompensations(policy, properties.qualityGateCheck());
    }
}
