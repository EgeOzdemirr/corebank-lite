package io.github.egeozdemirr.corebank.itgc.infrastructure.pack;

import io.github.egeozdemirr.corebank.itgc.application.EvidencePackFormat;
import io.github.egeozdemirr.corebank.itgc.application.KeyRetention;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** Evidence packs of the audit period (ADR-0034). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EvidencePackProperties.class)
class EvidencePackConfig {

    @Bean
    EvidencePackFormat evidencePackFormat(JsonMapper jsonMapper, EvidencePackProperties properties) {
        return new ZipEvidencePackFormat(jsonMapper, properties.applicationRevision());
    }

    @Bean
    KeyRetention keyRetention(EvidencePackProperties properties) {
        return new KeyRetention(properties.keyRetention());
    }
}
