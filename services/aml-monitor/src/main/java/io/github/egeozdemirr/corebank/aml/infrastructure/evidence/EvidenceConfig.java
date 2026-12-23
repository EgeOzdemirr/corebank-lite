package io.github.egeozdemirr.corebank.aml.infrastructure.evidence;

import io.github.egeozdemirr.corebank.aml.application.EvidencePackFormat;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** Evidence packs of closed cases (ADR-0034). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EvidenceProperties.class)
class EvidenceConfig {

    @Bean
    EvidencePackFormat evidencePackFormat(JsonMapper jsonMapper, EvidenceProperties properties) {
        return new ZipEvidencePackFormat(jsonMapper, properties.applicationRevision());
    }
}
